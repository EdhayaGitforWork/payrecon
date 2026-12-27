package com.capitalone.payrecon.casemgmt.ai;

import com.capitalone.payrecon.casemgmt.ai.tools.CaseTriageTools;
import com.capitalone.payrecon.casemgmt.domain.CaseEntity;
import com.capitalone.payrecon.casemgmt.repository.CaseRepository;
import com.capitalone.payrecon.domain.ai.CaseRecommendation;
import com.capitalone.payrecon.domain.ai.ResolutionAction;
import com.capitalone.payrecon.domain.event.ReconciliationBreakEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Autonomous AI Triage Agent utilizing Spring AI 1.0 GA.
 * Features:
 * - Retrieval-Augmented Generation (RAG) via pgvector top-5 semantic similarity search
 * - Dynamic context lookup via @Tool beans (merchant contracts & live ledger API)
 * - Structured Java record output enforcement with automatic retry on schema violation
 * - Hard 0.75 confidence + $50.00 SOX guardrail for human-in-the-loop escalation
 */
@Service
public class SpringAiTriageAgent {

    private static final Logger log = LoggerFactory.getLogger(SpringAiTriageAgent.class);
    private static final double CONFIDENCE_THRESHOLD = 0.75;
    private static final BigDecimal AUTO_RESOLVE_MAX_LIMIT = new BigDecimal("50.00");
    private static final int RAG_TOP_K = 5;
    private static final double RAG_SIMILARITY_THRESHOLD = 0.65;
    private static final int MAX_SCHEMA_RETRIES = 2;

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final CaseRepository caseRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final CaseTriageTools triageTools;
    private final BeanOutputConverter<CaseRecommendation> outputConverter;

    public SpringAiTriageAgent(
        ChatModel chatModel,
        VectorStore vectorStore,
        CaseRepository caseRepository,
        KafkaTemplate<String, Object> kafkaTemplate,
        CaseTriageTools triageTools
    ) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.vectorStore = vectorStore;
        this.caseRepository = caseRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.triageTools = triageTools;
        this.outputConverter = new BeanOutputConverter<>(CaseRecommendation.class);
    }

    public CaseRecommendation triageBreak(ReconciliationBreakEvent breakEvent) {
        log.info("Initiating Spring AI triage evaluation for caseId={}, merchantId={}",
            breakEvent.caseId(), breakEvent.merchantId());

        // 1. Persist initial FLAGGED case before tool lookups so ledger/case context is consistent
        CaseEntity persistedCase = caseRepository.findById(breakEvent.caseId())
            .orElseGet(() -> caseRepository.save(new CaseEntity(
                breakEvent.caseId(),
                breakEvent.merchantId(),
                breakEvent.transactionReference(),
                breakEvent.varianceAmount()
            )));

        // 2. RAG Retrieval: Fetch top-5 semantically similar historical resolved cases from pgvector
        String similarCasesContext = retrieveSimilarPastResolutions(breakEvent);
        String formatInstructions = outputConverter.getFormat();

        String systemPrompt = """
            You are PayRecon's AI Triage Analyst at Capital One.
            Investigate payment reconciliation breaks by querying merchant contracts
            and ledger audit breakdowns using your available tools, and consider the
            historically resolved cases provided as few-shot RAG context.
            Formulate a clear recommendation with a calibrated confidence score between 0.0 and 1.0.

            Strict Guidelines:
            - Any variance exceeding $50.00 MUST set requiresSupervisorApproval=true.
            - Provide explicit evidence citations based on tool responses and similar past cases.
            - Respond ONLY with valid JSON matching the requested schema.
            """;

        String userPrompt = """
            Investigate the following reconciliation break:
            - Case ID: %s
            - Merchant ID: %s
            - Transaction Reference: %s
            - Payment Rail: %s
            - Expected Amount: %s
            - Actual Settled Amount: %s
            - Variance Amount: %s
            - Reason: %s
            - Details: %s

            Historical Similar Resolved Cases (Top-%d from pgvector):
            %s

            %s
            """.formatted(
                breakEvent.caseId(),
                breakEvent.merchantId(),
                breakEvent.transactionReference(),
                breakEvent.rail(),
                breakEvent.expectedAmount(),
                breakEvent.actualAmount(),
                breakEvent.varianceAmount(),
                breakEvent.reason(),
                breakEvent.details(),
                RAG_TOP_K,
                similarCasesContext,
                formatInstructions
            );

        // 3. Execute LLM reasoning with @Tool calling + automatic retry on JSON schema violation
        CaseRecommendation recommendation = invokeWithSchemaRetry(breakEvent, systemPrompt, userPrompt);

        // 4. Apply Governance & Confidence Guardrails, persist state, and index resolved cases into pgvector
        applyGuardrailsAndPersist(persistedCase, breakEvent, recommendation);

        return recommendation;
    }

    /**
     * Retrieves top-5 semantically similar resolved cases from pgvector to ground model reasoning.
     */
    String retrieveSimilarPastResolutions(ReconciliationBreakEvent breakEvent) {
        String query = "Reconciliation break on rail %s for merchant %s reason %s variance %s details: %s"
            .formatted(
                breakEvent.rail(),
                breakEvent.merchantId(),
                breakEvent.reason(),
                breakEvent.varianceAmount(),
                breakEvent.details()
            );

        try {
            SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(RAG_TOP_K)
                .similarityThreshold(RAG_SIMILARITY_THRESHOLD)
                .build();

            List<Document> matches = vectorStore.similaritySearch(request);
            if (matches == null || matches.isEmpty()) {
                return "No semantically similar past resolutions found.";
            }

            return matches.stream()
                .map(doc -> "- [Case %s | Action: %s] %s".formatted(
                    doc.getMetadata().getOrDefault("caseId", "unknown"),
                    doc.getMetadata().getOrDefault("action", "unknown"),
                    doc.getText()
                ))
                .collect(Collectors.joining("\n"));
        } catch (Exception ex) {
            log.warn("pgvector RAG retrieval unavailable for caseId={}: {}", breakEvent.caseId(), ex.getMessage());
            return "Historical vector context temporarily unavailable.";
        }
    }

    /**
     * Indexes a newly resolved case into pgvector so future triage calls learn from verified resolutions.
     */
    public void indexResolvedCase(CaseEntity resolvedCase, String resolutionSummary) {
        String content = "Resolved case %s for merchant %s (txn %s, variance $%s). Action: %s. Rationale: %s"
            .formatted(
                resolvedCase.getCaseId(),
                resolvedCase.getMerchantId(),
                resolvedCase.getTransactionReference(),
                resolvedCase.getVarianceAmount(),
                resolvedCase.getRecommendedAction(),
                resolutionSummary
            );

        Document document = new Document(
            resolvedCase.getCaseId(),
            content,
            Map.of(
                "caseId", resolvedCase.getCaseId(),
                "merchantId", resolvedCase.getMerchantId(),
                "action", String.valueOf(resolvedCase.getRecommendedAction()),
                "varianceAmount", resolvedCase.getVarianceAmount().toPlainString()
            )
        );

        try {
            vectorStore.add(List.of(document));
            log.info("Indexed resolved case {} into pgvector store", resolvedCase.getCaseId());
        } catch (Exception ex) {
            log.warn("Failed to index resolved case {} into pgvector: {}", resolvedCase.getCaseId(), ex.getMessage());
        }
    }

    private CaseRecommendation invokeWithSchemaRetry(
        ReconciliationBreakEvent breakEvent,
        String systemPrompt,
        String userPrompt
    ) {
        String activeUserPrompt = userPrompt;
        Exception lastError = null;

        for (int attempt = 1; attempt <= MAX_SCHEMA_RETRIES; attempt++) {
            try {
                String rawResponse = chatClient.prompt()
                    .system(systemPrompt)
                    .user(activeUserPrompt)
                    .tools(triageTools)
                    .call()
                    .content();

                CaseRecommendation parsed = outputConverter.convert(rawResponse);
                if (parsed != null && parsed.action() != null) {
                    return parsed;
                }
                throw new IllegalStateException("Parsed CaseRecommendation was null or missing action");
            } catch (Exception ex) {
                lastError = ex;
                log.warn("Schema conversion failed on attempt {}/{} for caseId={}: {}",
                    attempt, MAX_SCHEMA_RETRIES, breakEvent.caseId(), ex.getMessage());
                activeUserPrompt = userPrompt + "\n\nPrevious response violated the JSON schema (" + ex.getMessage()
                    + "). Return ONLY valid JSON strictly matching the schema.";
            }
        }

        log.error("AI triage exhausted {} schema retries for caseId={}. Escalating to analyst queue.",
            MAX_SCHEMA_RETRIES, breakEvent.caseId(), lastError);
        return new CaseRecommendation(
            breakEvent.caseId(),
            ResolutionAction.ESCALATE_TO_ANALYST,
            BigDecimal.ZERO,
            0.0,
            "Automated triage fallback after schema/model error: " + (lastError != null ? lastError.getMessage() : "unknown"),
            List.of("SYSTEM_PARSING_FALLBACK"),
            true
        );
    }

    private void applyGuardrailsAndPersist(
        CaseEntity caseEntity,
        ReconciliationBreakEvent breakEvent,
        CaseRecommendation rec
    ) {
        boolean meetsConfidence = rec.confidenceScore() >= CONFIDENCE_THRESHOLD;
        boolean withinAutoLimit = breakEvent.varianceAmount().abs().compareTo(AUTO_RESOLVE_MAX_LIMIT) <= 0;
        boolean canAutoResolve = meetsConfidence && withinAutoLimit && !rec.requiresSupervisorApproval()
            && (rec.action() == ResolutionAction.AUTO_RESOLVE_FEE_WAIVER || rec.action() == ResolutionAction.AUTO_RESOLVE_TIMING_DELAY);

        caseEntity.applyAiTriage(
            rec.action().name(),
            rec.confidenceScore(),
            rec.rationale(),
            rec.evidenceCitations(),
            !canAutoResolve || rec.requiresSupervisorApproval(),
            canAutoResolve
        );
        caseRepository.save(caseEntity);

        if (canAutoResolve) {
            log.info("Case {} auto-resolved by AI with confidence {}", breakEvent.caseId(), rec.confidenceScore());
            kafkaTemplate.send("cases.resolved", breakEvent.merchantId(), rec);
            indexResolvedCase(caseEntity, rec.rationale());
        } else {
            log.warn("Case {} routed to human review (Confidence={}, WithinLimit={})",
                breakEvent.caseId(), rec.confidenceScore(), withinAutoLimit);
            kafkaTemplate.send("cases.analyst-queue", breakEvent.merchantId(), rec);
        }
    }
}
