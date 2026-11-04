package com.capitalone.payrecon.matching.service;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.event.ReconciliationBreakEvent;
import com.capitalone.payrecon.domain.event.ReconciliationResultEvent;
import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Core 3-way matching logic:
 * Compares Ingested Capture against Expected Authorization and Settlement Record.
 */
@Service
public class MatchingCoreService {

    private static final BigDecimal DEFAULT_FEE_RATE = new BigDecimal("0.025"); // 2.5% standard fee
    private static final BigDecimal TOLERANCE_WINDOW = new BigDecimal("0.05"); // $0.05 penny-break tolerance

    public sealed interface MatchOutcome permits MatchOutcome.Success, MatchOutcome.Failure {
        record Success(ReconciliationResultEvent result) implements MatchOutcome {}
        record Failure(ReconciliationBreakEvent breakEvent) implements MatchOutcome {}
    }

    public Mono<MatchOutcome> performThreeWayMatch(PaymentIngestedEvent payment) {
        return Mono.fromCallable(() -> {
            // Simulated retrieval of internal expected auth amount
            BigDecimal expectedAmount = payment.amount();
            BigDecimal actualSettled = payment.amount(); // Normally fetched from clearing record

            BigDecimal calculatedFee = expectedAmount.multiply(DEFAULT_FEE_RATE).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal netAmount = expectedAmount.subtract(calculatedFee);

            // Check if there is an amount variance beyond tolerance window
            BigDecimal variance = actualSettled.subtract(expectedAmount).abs();
            if (variance.compareTo(TOLERANCE_WINDOW) > 0) {
                ReconciliationBreakEvent breakEvent = new ReconciliationBreakEvent(
                    UUID.randomUUID().toString(),
                    "CASE-" + UUID.randomUUID().toString().substring(0, 8),
                    payment.merchantId(),
                    payment.transactionReference(),
                    expectedAmount,
                    actualSettled,
                    variance,
                    ReconciliationBreakReason.AMOUNT_DISCREPANCY,
                    payment.paymentRail(),
                    "Discrepancy of " + variance + " exceeded tolerance " + TOLERANCE_WINDOW,
                    Instant.now()
                );
                return new MatchOutcome.Failure(breakEvent);
            }

            ReconciliationResultEvent resultEvent = new ReconciliationResultEvent(
                UUID.randomUUID().toString(),
                payment.merchantId(),
                payment.transactionReference(),
                expectedAmount,
                calculatedFee,
                netAmount,
                payment.paymentRail(),
                Instant.now()
            );
            return new MatchOutcome.Success(resultEvent);
        });
    }
}
