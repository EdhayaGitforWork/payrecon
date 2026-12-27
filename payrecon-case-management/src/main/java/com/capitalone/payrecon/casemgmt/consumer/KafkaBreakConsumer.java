package com.capitalone.payrecon.casemgmt.consumer;

import com.capitalone.payrecon.casemgmt.ai.SpringAiTriageAgent;
import com.capitalone.payrecon.domain.event.ReconciliationBreakEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka consumer wiring 'payments.mismatched' breaks directly into the Spring AI Triage Agent.
 */
@Component
public class KafkaBreakConsumer {

    private static final Logger log = LoggerFactory.getLogger(KafkaBreakConsumer.class);

    private final SpringAiTriageAgent triageAgent;

    public KafkaBreakConsumer(SpringAiTriageAgent triageAgent) {
        this.triageAgent = triageAgent;
    }

    @KafkaListener(topics = "payments.mismatched", groupId = "case-management-group")
    public void onReconciliationBreak(ReconciliationBreakEvent breakEvent) {
        log.info("Received reconciliation break from Kafka: caseId={}, merchantId={}, variance={}",
            breakEvent.caseId(), breakEvent.merchantId(), breakEvent.varianceAmount());
        triageAgent.triageBreak(breakEvent);
    }
}
