package com.capitalone.payrecon.matching.pipeline;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.matching.service.MatchingCoreService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * Reactive reconciliation pipeline demonstrating Project Reactor backpressure operators.
 * Uses limitRate(256) prefetch boundary between the Kafka stream and downstream matching lookups.
 */
@Component
public class ReactiveReconciliationSubscriber {

    private static final Logger log = LoggerFactory.getLogger(ReactiveReconciliationSubscriber.class);
    public static final String TOPIC_PAYMENTS_RECONCILED = "payments.reconciled";
    public static final String TOPIC_PAYMENTS_MISMATCHED = "payments.mismatched";

    private final MatchingCoreService matchingService;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public ReactiveReconciliationSubscriber(
        MatchingCoreService matchingService,
        KafkaTemplate<String, Object> kafkaTemplate
    ) {
        this.matchingService = matchingService;
        this.kafkaTemplate = kafkaTemplate;
    }

    public void processPaymentStream(Flux<PaymentIngestedEvent> incomingPayments) {
        incomingPayments
            // Explicit prefetch boundary: requests 256 items at a time from Kafka to prevent OOM
            .limitRate(256)
            .publishOn(Schedulers.boundedElastic())
            .flatMap(payment -> matchingService.performThreeWayMatch(payment)
                .doOnNext(outcome -> {
                    switch (outcome) {
                        case MatchingCoreService.MatchOutcome.Success success -> {
                            log.info("Transaction reconciled successfully: ref={}", success.result().transactionReference());
                            kafkaTemplate.send(TOPIC_PAYMENTS_RECONCILED, success.result().merchantId(), success.result());
                        }
                        case MatchingCoreService.MatchOutcome.Failure failure -> {
                            log.warn("Reconciliation break flagged: caseId={}, variance={}",
                                failure.breakEvent().caseId(), failure.breakEvent().varianceAmount());
                            kafkaTemplate.send(TOPIC_PAYMENTS_MISMATCHED, failure.breakEvent().merchantId(), failure.breakEvent());
                        }
                    }
                })
                .onErrorResume(e -> {
                    log.error("Error processing reconciliation for payment: {}", payment.eventId(), e);
                    return reactor.core.publisher.Mono.empty();
                }),
                16 // Concurrency window
            )
            .subscribe();
    }
}
