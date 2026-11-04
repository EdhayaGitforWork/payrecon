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
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Autonomous AI Triage Agent utilizing Spring AI with GPT-4o.
 * Features:
 * - Dynamic context lookup via @Tool beans
 * - Structured Java record output enforcement
 * - Strict 0.75 confidence guardrail for human-in-the-loop escalation
 */
@Service
public class SpringAiTriageAgent {

    private static final Logger log = LoggerFactory.getLogger(SpringAiTriageAgent.class);
    private static final double CONFIDENCE_THRESHOLD = 0.75;
    private static final BigDecimal AUTO_RESOLVE_MAX_LIMIT = new BigDecimal("50.00");

    private final ChatClient chatClient;
    private final CaseRepository caseRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final CaseTriageTools triageTools;
    private final BeanOutputConverter<CaseRecommendation> outputConverter;

    public SpringAiTriageAgent(
        ChatModel chatModel,
        CaseRepository caseRepository,
        KafkaTemplate<String, Object> kafkaTemplate,
        CaseTriageTools triageTools
    ) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.caseRepository = caseRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.triageTools = triageTools;
        this.outputConverter = new BeanOutputConverter<>(CaseRecommendation.class);
    }

    public CaseRecommendation triageBreak(ReconciliationBreakEvent breakEvent) {
        log.info("Initiating Spring AI triage evaluation for caseId={}, merchantId={}",
            breakEvent.caseId(), breakEvent.merchantId());

        String formatInstructions = outputConverter.getFormat();

        String systemPrompt = """
            You are PayRecon's AI Triage Analyst at Capital One.
            Your role is to investigate payment reconciliation breaks by querying merchant contracts
            and ledger audit breakdowns using your available tools.
            Formulate a clear recommendation with a calibrated confidence score between 0.0 and 1.0.
            
            Strict Guidelines:
            - Any variance exceeding $50.00 MUST require supervisor approval.
            - Provide explicit evidence citations based on tool responses.
            """;

        String userPrompt = """
            Investigate the following reconciliation break:
            - Case ID: %s
            - Merchant ID: %s
            - Transaction Reference: %s
            - Variance Amount: %s
            - Reason: %s
            - Details: %s
            
            %s
            """.formatted(
                breakEvent.caseId(),
                breakEvent.merchantId(),
                breakEvent.transactionReference(),
                breakEvent.varianceAmount(),
                breakEvent.reason(),
                breakEvent.details(),
                formatInstructions
            );

        CaseRecommendation recommendation;
        try {
            String rawResponse = chatClient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .tools(triageTools)
                .call()
                .content();

            recommendation = outputConverter.convert(rawResponse);
        } catch (Exception ex) {
            log.error("AI triage execution or structured parsing failed. Falling back to human review.", ex);
            recommendation = new CaseRecommendation(
                breakEvent.caseId(),
                ResolutionAction.ESCALATE_TO_ANALYST,
                BigDecimal.ZERO,
                0.0,
                "Automated triage error: " + ex.getMessage(),
                List.of("SYSTEM_PARSING_FALLBACK"),
                true
            );
        }

        // Apply Governance & Confidence Guardrails
        applyGuardrailsAndPersist(breakEvent, recommendation);

        return recommendation;
    }

    private void applyGuardrailsAndPersist(ReconciliationBreakEvent breakEvent, CaseRecommendation rec) {
        CaseEntity caseEntity = caseRepository.findById(breakEvent.caseId())
            .orElseGet(() -> new CaseEntity(
                breakEvent.caseId(),
                breakEvent.merchantId(),
                breakEvent.transactionReference(),
                breakEvent.varianceAmount()
            ));

        boolean meetsConfidence = rec.confidenceScore() >= CONFIDENCE_THRESHOLD;
        boolean withinAutoLimit = breakEvent.varianceAmount().compareTo(AUTO_RESOLVE_MAX_LIMIT) <= 0;
        boolean canAutoResolve = meetsConfidence && withinAutoLimit && !rec.requiresSupervisorApproval()
            && (rec.action() == ResolutionAction.AUTO_RESOLVE_FEE_WAIVER || rec.action() == ResolutionAction.AUTO_RESOLVE_TIMING_DELAY);

        if (canAutoResolve) {
            log.info("Case {} auto-resolved by AI with confidence {}", breakEvent.caseId(), rec.confidenceScore());
            caseEntity.applyAiTriage(rec.confidenceScore(), rec.rationale(), true);
            kafkaTemplate.send("cases.resolved", breakEvent.merchantId(), rec);
        } else {
            log.warn("Case {} routed to human review (Confidence={}, WithinLimit={})",
                breakEvent.caseId(), rec.confidenceScore(), withinAutoLimit);
            caseEntity.applyAiTriage(rec.confidenceScore(), rec.rationale(), false);
            kafkaTemplate.send("cases.analyst-queue", breakEvent.merchantId(), rec);
        }

        caseRepository.save(caseEntity);
    }
}
