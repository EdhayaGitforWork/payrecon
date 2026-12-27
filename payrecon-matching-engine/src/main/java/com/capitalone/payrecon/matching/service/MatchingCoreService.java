package com.capitalone.payrecon.matching.service;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.event.ReconciliationBreakEvent;
import com.capitalone.payrecon.domain.event.ReconciliationResultEvent;
import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Core 3-way matching logic:
 * Correlates Leg 1 (Internal Authorization), Leg 2 (Gateway Capture), and Leg 3 (Bank Settlement/Clearing).
 * Raises typed ReconciliationBreakEvent failures on duplicate capture, missing settlement,
 * amount discrepancy, or interchange fee mismatch beyond the $0.05 tolerance window.
 */
@Service
public class MatchingCoreService {

    private static final BigDecimal DEFAULT_FEE_RATE = new BigDecimal("0.025"); // 2.5% standard fee
    private static final BigDecimal TOLERANCE_WINDOW = new BigDecimal("0.05");  // $0.05 penny-break tolerance

    private final Map<String, ThreeWayLegState> correlationStore = new ConcurrentHashMap<>();
    private final Set<String> reconciledReferences = ConcurrentHashMap.newKeySet();

    public sealed interface MatchOutcome permits MatchOutcome.Pending, MatchOutcome.Success, MatchOutcome.Failure {
        record Pending(String transactionReference, String awaitingLeg) implements MatchOutcome {}
        record Success(ReconciliationResultEvent result) implements MatchOutcome {}
        record Failure(ReconciliationBreakEvent breakEvent) implements MatchOutcome {}
    }

    private static final class ThreeWayLegState {
        BigDecimal authorizedAmount;
        BigDecimal capturedAmount;
        BigDecimal settledAmount;
        BigDecimal clearingFee;
    }

    public Mono<MatchOutcome> performThreeWayMatch(PaymentIngestedEvent payment) {
        return Mono.fromCallable(() -> evaluateThreeWay(payment));
    }

    private MatchOutcome evaluateThreeWay(PaymentIngestedEvent payment) {
        String txnRef = payment.transactionReference();
        Map<String, String> meta = payment.metadata() != null ? payment.metadata() : Map.of();

        // 1. Detect Duplicate Capture / Settlement on an already reconciled transaction
        if (reconciledReferences.contains(txnRef)) {
            return failure(
                payment,
                payment.amount(),
                payment.amount().multiply(BigDecimal.valueOf(2)),
                payment.amount(),
                ReconciliationBreakReason.DUPLICATE_CAPTURE,
                "Duplicate capture/settlement received for already reconciled transaction " + txnRef
            );
        }

        // 2. Correlate multi-leg arrival if explicit eventLeg is supplied (AUTH -> CAPTURE -> SETTLEMENT)
        String eventLeg = meta.get("eventLeg");
        if (eventLeg != null && !eventLeg.isBlank()) {
            ThreeWayLegState state = correlationStore.computeIfAbsent(txnRef, k -> new ThreeWayLegState());
            synchronized (state) {
                switch (eventLeg.toUpperCase()) {
                    case "AUTH" -> state.authorizedAmount = payment.amount();
                    case "CAPTURE" -> state.capturedAmount = payment.amount();
                    case "SETTLEMENT" -> {
                        state.settledAmount = payment.amount();
                        if (meta.containsKey("clearingFee")) {
                            state.clearingFee = parseDecimal(meta.get("clearingFee"), null);
                        }
                    }
                    default -> {
                        // Treat unknown leg as capture
                        state.capturedAmount = payment.amount();
                    }
                }

                if (state.authorizedAmount == null) {
                    if (state.settledAmount != null) {
                        correlationStore.remove(txnRef);
                        return failure(
                            payment,
                            BigDecimal.ZERO,
                            state.settledAmount,
                            state.settledAmount,
                            ReconciliationBreakReason.MISSING_AUTH_LEG,
                            "Settlement received without a matching internal authorization leg"
                        );
                    }
                    return new MatchOutcome.Pending(txnRef, "AUTH");
                }
                if (state.capturedAmount == null) {
                    return new MatchOutcome.Pending(txnRef, "CAPTURE");
                }
                if (state.settledAmount == null) {
                    return new MatchOutcome.Pending(txnRef, "SETTLEMENT");
                }

                correlationStore.remove(txnRef);
                return reconcileLegs(payment, state.authorizedAmount, state.capturedAmount, state.settledAmount, state.clearingFee);
            }
        }

        // 3. Single-envelope mode: extract independent leg amounts from event metadata (or flag missing settlement)
        if ("true".equalsIgnoreCase(meta.get("settlementMissing"))) {
            return failure(
                payment,
                payment.amount(),
                BigDecimal.ZERO,
                payment.amount(),
                ReconciliationBreakReason.MISSING_SETTLEMENT_LEG,
                "Capture confirmed on rail " + payment.paymentRail() + " but bank clearing leg is missing"
            );
        }

        BigDecimal expectedAuth = parseDecimal(meta.get("authorizedAmount"), payment.amount());
        BigDecimal captured = payment.amount();
        BigDecimal actualSettled = parseDecimal(meta.get("settledAmount"), captured);
        BigDecimal actualFee = parseDecimal(meta.get("clearingFee"), null);

        return reconcileLegs(payment, expectedAuth, captured, actualSettled, actualFee);
    }

    private MatchOutcome reconcileLegs(
        PaymentIngestedEvent payment,
        BigDecimal expectedAuth,
        BigDecimal captured,
        BigDecimal actualSettled,
        BigDecimal actualFee
    ) {
        BigDecimal expectedFee = expectedAuth.multiply(DEFAULT_FEE_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal effectiveFee = actualFee != null ? actualFee : expectedFee;

        // Check Leg 1 (Auth) vs Leg 2 (Capture) vs Leg 3 (Gross Settled)
        BigDecimal grossVariance = actualSettled.subtract(expectedAuth).abs();
        BigDecimal captureVariance = captured.subtract(expectedAuth).abs();

        if (grossVariance.compareTo(TOLERANCE_WINDOW) > 0) {
            return failure(
                payment,
                expectedAuth,
                actualSettled,
                grossVariance,
                ReconciliationBreakReason.AMOUNT_DISCREPANCY,
                "Settled amount " + actualSettled + " differs from authorized " + expectedAuth
                    + " by " + grossVariance + " (tolerance " + TOLERANCE_WINDOW + ")"
            );
        }

        if (captureVariance.compareTo(TOLERANCE_WINDOW) > 0) {
            return failure(
                payment,
                expectedAuth,
                captured,
                captureVariance,
                ReconciliationBreakReason.AMOUNT_DISCREPANCY,
                "Captured amount " + captured + " differs from authorized " + expectedAuth
                    + " by " + captureVariance
            );
        }

        // Check contracted interchange / processing fee variance
        BigDecimal feeVariance = effectiveFee.subtract(expectedFee).abs();
        if (feeVariance.compareTo(TOLERANCE_WINDOW) > 0) {
            return failure(
                payment,
                expectedFee,
                effectiveFee,
                feeVariance,
                ReconciliationBreakReason.INTERCHANGE_FEE_MISMATCH,
                "Clearing fee " + effectiveFee + " exceeded contracted fee " + expectedFee
                    + " by " + feeVariance
            );
        }

        BigDecimal netAmount = expectedAuth.subtract(effectiveFee);
        reconciledReferences.add(payment.transactionReference());

        ReconciliationResultEvent resultEvent = new ReconciliationResultEvent(
            UUID.randomUUID().toString(),
            payment.merchantId(),
            payment.transactionReference(),
            expectedAuth,
            effectiveFee,
            netAmount,
            payment.paymentRail(),
            Instant.now()
        );
        return new MatchOutcome.Success(resultEvent);
    }

    private MatchOutcome.Failure failure(
        PaymentIngestedEvent payment,
        BigDecimal expected,
        BigDecimal actual,
        BigDecimal variance,
        ReconciliationBreakReason reason,
        String details
    ) {
        ReconciliationBreakEvent breakEvent = new ReconciliationBreakEvent(
            UUID.randomUUID().toString(),
            "CASE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
            payment.merchantId(),
            payment.transactionReference(),
            expected,
            actual,
            variance,
            reason,
            payment.paymentRail(),
            details,
            Instant.now()
        );
        return new MatchOutcome.Failure(breakEvent);
    }

    private static BigDecimal parseDecimal(String value, BigDecimal fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return new BigDecimal(value.trim());
    }
}
