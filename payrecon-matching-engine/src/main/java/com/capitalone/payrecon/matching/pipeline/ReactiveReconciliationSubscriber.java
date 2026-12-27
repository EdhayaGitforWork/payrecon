package com.capitalone.payrecon.matching.pipeline;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.matching.service.MatchingCoreService;
import jakarta.annotation.PreDestroy;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;
import reactor.kafka.receiver.KafkaReceiver;
import reactor.kafka.receiver.ReceiverOptions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Reactive reconciliation pipeline demonstrating Project Reactor backpressure operators.
 * Uses limitRate(256) prefetch boundary between the Reactor Kafka subscriber and downstream matching.
 */
@Component
public class ReactiveReconciliationSubscriber {

    private static final Logger log = LoggerFactory.getLogger(ReactiveReconciliationSubscriber.class);
    public static final String TOPIC_PAYMENTS_INGESTED = "payments.ingested";
    public static final String TOPIC_PAYMENTS_RECONCILED = "payments.reconciled";
    public static final String TOPIC_PAYMENTS_MISMATCHED = "payments.mismatched";
    private static final int MAX_RECENT_EVENTS = 100;

    private final MatchingCoreService matchingService;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String bootstrapServers;
    private final String consumerGroupId;
    private final boolean kafkaEnabled;

    private final Sinks.Many<FeedItem> liveFeedSink = Sinks.many().multicast().directBestEffort();
    private final Deque<FeedItem> recentFeed = new ConcurrentLinkedDeque<>();
    private Disposable activeSubscription;

    public record FeedItem(
        String eventId,
        String merchantId,
        String transactionReference,
        BigDecimal amount,
        String currency,
        String rail,
        String status,
        double riskScore,
        Instant timestamp
    ) {}

    public ReactiveReconciliationSubscriber(
        MatchingCoreService matchingService,
        KafkaTemplate<String, Object> kafkaTemplate,
        @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
        @Value("${spring.kafka.consumer.group-id:matching-engine-group}") String consumerGroupId,
        @Value("${payrecon.matching.kafka.enabled:true}") boolean kafkaEnabled
    ) {
        this.matchingService = matchingService;
        this.kafkaTemplate = kafkaTemplate;
        this.bootstrapServers = bootstrapServers;
        this.consumerGroupId = consumerGroupId;
        this.kafkaEnabled = kafkaEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startKafkaConsumer() {
        if (!kafkaEnabled) {
            log.info("Reactor Kafka matching consumer disabled by configuration");
            return;
        }

        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, consumerGroupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, JsonDeserializer.class);
        props.put(JsonDeserializer.TRUSTED_PACKAGES, "com.capitalone.payrecon.domain.*");
        props.put(JsonDeserializer.VALUE_DEFAULT_TYPE, PaymentIngestedEvent.class.getName());

        ReceiverOptions<String, PaymentIngestedEvent> receiverOptions = ReceiverOptions
            .<String, PaymentIngestedEvent>create(props)
            .subscription(Collections.singleton(TOPIC_PAYMENTS_INGESTED));

        Flux<PaymentIngestedEvent> kafkaStream = KafkaReceiver.create(receiverOptions)
            .receive()
            .doOnNext(record -> record.receiverOffset().acknowledge())
            .map(record -> record.value());

        log.info("Starting Reactor Kafka reconciliation stream on topic={} with prefetch=256", TOPIC_PAYMENTS_INGESTED);
        this.activeSubscription = processPaymentStream(kafkaStream);
    }

    public Disposable processPaymentStream(Flux<PaymentIngestedEvent> incomingPayments) {
        return incomingPayments
            // Explicit prefetch boundary: requests 256 items at a time from Kafka to prevent OOM
            .limitRate(256)
            .publishOn(Schedulers.boundedElastic())
            .flatMap(payment -> matchingService.performThreeWayMatch(payment)
                .doOnNext(outcome -> dispatchOutcome(payment, outcome))
                .onErrorResume(e -> {
                    log.error("Error processing reconciliation for payment: {}", payment.eventId(), e);
                    return Mono.empty();
                }),
                16 // Bounded concurrency window
            )
            .subscribe();
    }

    void dispatchOutcome(PaymentIngestedEvent payment, MatchingCoreService.MatchOutcome outcome) {
        if (outcome instanceof MatchingCoreService.MatchOutcome.Success success) {
            log.info("Transaction reconciled successfully: ref={}", success.result().transactionReference());
            kafkaTemplate.send(TOPIC_PAYMENTS_RECONCILED, success.result().merchantId(), success.result());
            recordFeed(payment, "RECONCILED");
        } else if (outcome instanceof MatchingCoreService.MatchOutcome.Failure failure) {
            log.warn("Reconciliation break flagged: caseId={}, reason={}, variance={}",
                failure.breakEvent().caseId(), failure.breakEvent().reason(), failure.breakEvent().varianceAmount());
            kafkaTemplate.send(TOPIC_PAYMENTS_MISMATCHED, failure.breakEvent().merchantId(), failure.breakEvent());
            recordFeed(payment, "MISMATCHED");
        } else if (outcome instanceof MatchingCoreService.MatchOutcome.Pending pending) {
            log.debug("Awaiting remaining 3-way leg {} for ref={}", pending.awaitingLeg(), pending.transactionReference());
            recordFeed(payment, "INGESTED");
        }
    }

    private void recordFeed(PaymentIngestedEvent payment, String status) {
        FeedItem item = new FeedItem(
            payment.eventId(),
            payment.merchantId(),
            payment.transactionReference(),
            payment.amount(),
            payment.currency(),
            payment.paymentRail().name(),
            status,
            0.0,
            Instant.now()
        );
        recentFeed.addFirst(item);
        while (recentFeed.size() > MAX_RECENT_EVENTS) {
            recentFeed.pollLast();
        }
        liveFeedSink.tryEmitNext(item);
    }

    public List<FeedItem> getRecentFeed() {
        return List.copyOf(recentFeed);
    }

    public Flux<FeedItem> streamLiveFeed() {
        return liveFeedSink.asFlux();
    }

    @PreDestroy
    public void shutdown() {
        if (activeSubscription != null && !activeSubscription.isDisposed()) {
            activeSubscription.dispose();
        }
    }
}
