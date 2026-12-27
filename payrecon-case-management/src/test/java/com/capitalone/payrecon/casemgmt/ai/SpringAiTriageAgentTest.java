package com.capitalone.payrecon.casemgmt.ai;

import com.capitalone.payrecon.casemgmt.ai.tools.CaseTriageTools;
import com.capitalone.payrecon.casemgmt.domain.CaseEntity;
import com.capitalone.payrecon.casemgmt.repository.CaseRepository;
import com.capitalone.payrecon.casemgmt.repository.MerchantContractRepository;
import com.capitalone.payrecon.domain.ai.CaseRecommendation;
import com.capitalone.payrecon.domain.ai.ResolutionAction;
import com.capitalone.payrecon.domain.event.ReconciliationBreakEvent;
import com.capitalone.payrecon.domain.model.PaymentRail;
import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.SendResult;
import org.springframework.web.client.RestClient;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class SpringAiTriageAgentTest {

    private AtomicReference<String> cannedModelJson;
    private AtomicInteger ragSearchCalls;
    private List<Document> indexedDocuments;
    private List<String> publishedTopics;
    private Map<String, CaseEntity> inMemoryCases;
    private SpringAiTriageAgent agent;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        cannedModelJson = new AtomicReference<>();
        ragSearchCalls = new AtomicInteger(0);
        indexedDocuments = new ArrayList<>();
        publishedTopics = new ArrayList<>();
        inMemoryCases = new ConcurrentHashMap<>();

        ChatModel stubChatModel = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage(cannedModelJson.get()))));
            }
        };

        VectorStore stubVectorStore = new VectorStore() {
            @Override
            public void add(List<Document> documents) {
                indexedDocuments.addAll(documents);
            }

            @Override
            public void delete(List<String> idList) {}

            @Override
            public void delete(Filter.Expression filterExpression) {}

            @Override
            public List<Document> similaritySearch(SearchRequest request) {
                ragSearchCalls.incrementAndGet();
                return List.of(new Document(
                    "CASE-OLD-1",
                    "Past fee waiver resolved for Stripe FX spread",
                    Map.of("caseId", "CASE-OLD-1", "action", "AUTO_RESOLVE_FEE_WAIVER")
                ));
            }
        };

        CaseRepository stubCaseRepo = (CaseRepository) Proxy.newProxyInstance(
            CaseRepository.class.getClassLoader(),
            new Class<?>[] { CaseRepository.class },
            (proxy, method, args) -> switch (method.getName()) {
                case "findById" -> Optional.ofNullable(inMemoryCases.get(args[0]));
                case "save" -> {
                    CaseEntity entity = (CaseEntity) args[0];
                    inMemoryCases.put(entity.getCaseId(), entity);
                    yield entity;
                }
                case "findByTransactionReference" -> inMemoryCases.values().stream()
                    .filter(c -> c.getTransactionReference().equals(args[0]))
                    .findFirst();
                default -> null;
            }
        );

        MerchantContractRepository stubMerchantRepo = (MerchantContractRepository) Proxy.newProxyInstance(
            MerchantContractRepository.class.getClassLoader(),
            new Class<?>[] { MerchantContractRepository.class },
            (proxy, method, args) -> Optional.empty()
        );

        ProducerFactory<String, Object> stubFactory = (ProducerFactory<String, Object>) Proxy.newProxyInstance(
            ProducerFactory.class.getClassLoader(),
            new Class<?>[] { ProducerFactory.class },
            (proxy, method, args) -> "transactionCapable".equals(method.getName()) ? Boolean.FALSE : null
        );

        KafkaTemplate<String, Object> stubKafkaTemplate = new KafkaTemplate<>(stubFactory) {
            @Override
            public CompletableFuture<SendResult<String, Object>> send(String topic, String key, Object data) {
                publishedTopics.add(topic);
                return CompletableFuture.completedFuture(null);
            }
        };

        CaseTriageTools tools = new CaseTriageTools(stubMerchantRepo, stubCaseRepo, RestClient.builder(), "http://localhost:8084");
        agent = new SpringAiTriageAgent(stubChatModel, stubVectorStore, stubCaseRepo, stubKafkaTemplate, tools);
    }

    @Test
    void queriesPgVectorRagAndAutoResolvesHighConfidenceSmallFeeBreak() {
        cannedModelJson.set("""
            {
              "caseId": "CASE-101",
              "action": "AUTO_RESOLVE_FEE_WAIVER",
              "suggestedAdjustmentAmount": 2.50,
              "confidenceScore": 0.92,
              "rationale": "Matches contracted Stripe cross-border fee tier.",
              "evidenceCitations": ["CASE-OLD-1", "Merchant contract tier 1"],
              "requiresSupervisorApproval": false
            }
            """);

        ReconciliationBreakEvent breakEvent = new ReconciliationBreakEvent(
            "brk-1", "CASE-101", "MERCHANT_ACME", "TXN-101",
            new BigDecimal("1000.00"), new BigDecimal("997.50"), new BigDecimal("2.50"),
            ReconciliationBreakReason.INTERCHANGE_FEE_MISMATCH, PaymentRail.STRIPE,
            "Fee variance $2.50", Instant.now()
        );

        CaseRecommendation result = agent.triageBreak(breakEvent);

        assertThat(result.action()).isEqualTo(ResolutionAction.AUTO_RESOLVE_FEE_WAIVER);
        assertThat(result.confidenceScore()).isEqualTo(0.92);
        assertThat(ragSearchCalls.get()).isEqualTo(1);
        assertThat(publishedTopics).containsExactly("cases.resolved");
        assertThat(indexedDocuments).hasSize(1);
        assertThat(inMemoryCases.get("CASE-101").getStatus()).isEqualTo(CaseEntity.CaseStatus.RESOLVED);
    }

    @Test
    void enforcesGuardrailAndRoutesHighValueBreakToAnalystQueue() {
        cannedModelJson.set("""
            {
              "caseId": "CASE-202",
              "action": "AUTO_RESOLVE_FEE_WAIVER",
              "suggestedAdjustmentAmount": 250.00,
              "confidenceScore": 0.95,
              "rationale": "Attempted auto resolve on large variance.",
              "evidenceCitations": ["Ledger audit"],
              "requiresSupervisorApproval": false
            }
            """);

        ReconciliationBreakEvent highValueBreak = new ReconciliationBreakEvent(
            "brk-2", "CASE-202", "MERCHANT_GLOBAL", "TXN-202",
            new BigDecimal("10000.00"), new BigDecimal("9750.00"), new BigDecimal("250.00"),
            ReconciliationBreakReason.AMOUNT_DISCREPANCY, PaymentRail.ACH_NACHA,
            "Variance $250 exceeds $50 cap", Instant.now()
        );

        agent.triageBreak(highValueBreak);

        assertThat(ragSearchCalls.get()).isEqualTo(1);
        assertThat(publishedTopics).containsExactly("cases.analyst-queue");
        assertThat(indexedDocuments).isEmpty();
        assertThat(inMemoryCases.get("CASE-202").getStatus()).isEqualTo(CaseEntity.CaseStatus.UNDER_REVIEW);
    }
}
