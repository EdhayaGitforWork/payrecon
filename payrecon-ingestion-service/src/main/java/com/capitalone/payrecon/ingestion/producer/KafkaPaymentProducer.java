package com.capitalone.payrecon.ingestion.producer;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

/**
 * Idempotent Kafka producer for the 'payments.ingested' topic.
 * Partitioned strictly by merchantId to preserve per-merchant total ordering.
 */
@Component
public class KafkaPaymentProducer {

    private static final Logger log = LoggerFactory.getLogger(KafkaPaymentProducer.class);
    public static final String TOPIC_PAYMENTS_INGESTED = "payments.ingested";

    private final KafkaTemplate<String, PaymentIngestedEvent> kafkaTemplate;

    public KafkaPaymentProducer(KafkaTemplate<String, PaymentIngestedEvent> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public CompletableFuture<SendResult<String, PaymentIngestedEvent>> publish(PaymentIngestedEvent event) {
        // Message key is merchantId to guarantee per-merchant partition affinity
        return kafkaTemplate.send(TOPIC_PAYMENTS_INGESTED, event.merchantId(), event)
            .whenComplete((result, ex) -> {
                if (ex != null) {
                    log.error("Failed to publish PaymentIngestedEvent: eventId={}, merchantId={}",
                        event.eventId(), event.merchantId(), ex);
                } else {
                    log.info("Published PaymentIngestedEvent to topic={}, partition={}, offset={}",
                        TOPIC_PAYMENTS_INGESTED,
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
                }
            });
    }
}
