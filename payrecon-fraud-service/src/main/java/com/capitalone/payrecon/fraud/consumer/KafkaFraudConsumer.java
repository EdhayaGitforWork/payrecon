package com.capitalone.payrecon.fraud.consumer;

import com.capitalone.payrecon.domain.event.FraudScoredEvent;
import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.fraud.engine.FraudScoringEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class KafkaFraudConsumer {

    private static final Logger log = LoggerFactory.getLogger(KafkaFraudConsumer.class);
    public static final String TOPIC_FRAUD_FLAGGED = "fraud.flagged";

    private final FraudScoringEngine scoringEngine;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public KafkaFraudConsumer(FraudScoringEngine scoringEngine, KafkaTemplate<String, Object> kafkaTemplate) {
        this.scoringEngine = scoringEngine;
        this.kafkaTemplate = kafkaTemplate;
    }

    @KafkaListener(topics = "payments.ingested", groupId = "fraud-detector-group")
    public void onPaymentIngested(PaymentIngestedEvent event) {
        log.debug("Evaluating fraud score for eventId={}, merchantId={}", event.eventId(), event.merchantId());
        FraudScoredEvent scored = scoringEngine.evaluate(event);

        if (scored.flagged()) {
            log.warn("HIGH RISK TRANSACTION FLAGGED: txnRef={}, score={}, factors={}",
                scored.transactionReference(), scored.riskScore(), scored.riskFactors());
            kafkaTemplate.send(TOPIC_FRAUD_FLAGGED, scored.merchantId(), scored);
        } else {
            log.info("Transaction passed inline risk check: txnRef={}, score={}",
                scored.transactionReference(), scored.riskScore());
        }
    }
}
