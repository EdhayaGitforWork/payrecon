package com.capitalone.payrecon.matching.service;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.model.PaymentRail;
import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MatchingCoreServiceTest {

    private MatchingCoreService matchingService;

    @BeforeEach
    void setUp() {
        matchingService = new MatchingCoreService();
    }

    @Test
    void correlatesThreeSeparateLegsAndReconcilesWhenBalanced() {
        PaymentIngestedEvent auth = event("TXN-3WAY-1", "1000.00", Map.of("eventLeg", "AUTH"));
        PaymentIngestedEvent capture = event("TXN-3WAY-1", "1000.00", Map.of("eventLeg", "CAPTURE"));
        PaymentIngestedEvent settlement = event("TXN-3WAY-1", "1000.00",
            Map.of("eventLeg", "SETTLEMENT", "clearingFee", "25.00"));

        StepVerifier.create(matchingService.performThreeWayMatch(auth))
            .assertNext(o -> assertThat(o).isInstanceOf(MatchingCoreService.MatchOutcome.Pending.class))
            .verifyComplete();

        StepVerifier.create(matchingService.performThreeWayMatch(capture))
            .assertNext(o -> assertThat(o).isInstanceOf(MatchingCoreService.MatchOutcome.Pending.class))
            .verifyComplete();

        StepVerifier.create(matchingService.performThreeWayMatch(settlement))
            .assertNext(o -> {
                assertThat(o).isInstanceOf(MatchingCoreService.MatchOutcome.Success.class);
                var success = (MatchingCoreService.MatchOutcome.Success) o;
                assertThat(success.result().grossAmount()).isEqualByComparingTo("1000.00");
                assertThat(success.result().feeAmount()).isEqualByComparingTo("25.00");
                assertThat(success.result().netAmount()).isEqualByComparingTo("975.00");
            })
            .verifyComplete();
    }

    @Test
    void raisesAmountDiscrepancyBreakWhenShortSettled() {
        PaymentIngestedEvent shortSettled = event("TXN-BREAK-1", "1000.00",
            Map.of("authorizedAmount", "1000.00", "settledAmount", "980.00"));

        StepVerifier.create(matchingService.performThreeWayMatch(shortSettled))
            .assertNext(o -> {
                assertThat(o).isInstanceOf(MatchingCoreService.MatchOutcome.Failure.class);
                var failure = (MatchingCoreService.MatchOutcome.Failure) o;
                assertThat(failure.breakEvent().reason()).isEqualTo(ReconciliationBreakReason.AMOUNT_DISCREPANCY);
                assertThat(failure.breakEvent().varianceAmount()).isEqualByComparingTo("20.00");
            })
            .verifyComplete();
    }

    @Test
    void raisesInterchangeFeeMismatchWhenClearingFeeExceedsContract() {
        PaymentIngestedEvent feeOverrun = event("TXN-FEE-1", "1000.00",
            Map.of("authorizedAmount", "1000.00", "settledAmount", "1000.00", "clearingFee", "31.50"));

        StepVerifier.create(matchingService.performThreeWayMatch(feeOverrun))
            .assertNext(o -> {
                assertThat(o).isInstanceOf(MatchingCoreService.MatchOutcome.Failure.class);
                var failure = (MatchingCoreService.MatchOutcome.Failure) o;
                assertThat(failure.breakEvent().reason()).isEqualTo(ReconciliationBreakReason.INTERCHANGE_FEE_MISMATCH);
                assertThat(failure.breakEvent().varianceAmount()).isEqualByComparingTo("6.50");
            })
            .verifyComplete();
    }

    @Test
    void raisesDuplicateCaptureOnReplayedReconciledTransaction() {
        PaymentIngestedEvent first = event("TXN-DUP-1", "500.00",
            Map.of("authorizedAmount", "500.00", "settledAmount", "500.00"));

        StepVerifier.create(matchingService.performThreeWayMatch(first))
            .assertNext(o -> assertThat(o).isInstanceOf(MatchingCoreService.MatchOutcome.Success.class))
            .verifyComplete();

        StepVerifier.create(matchingService.performThreeWayMatch(first))
            .assertNext(o -> {
                assertThat(o).isInstanceOf(MatchingCoreService.MatchOutcome.Failure.class);
                var failure = (MatchingCoreService.MatchOutcome.Failure) o;
                assertThat(failure.breakEvent().reason()).isEqualTo(ReconciliationBreakReason.DUPLICATE_CAPTURE);
            })
            .verifyComplete();
    }

    private static PaymentIngestedEvent event(String txnRef, String amount, Map<String, String> meta) {
        return new PaymentIngestedEvent(
            "evt-" + txnRef, "idemp-" + txnRef, "MERCHANT_ACME", txnRef,
            new BigDecimal(amount), "USD", PaymentRail.STRIPE, "prov-" + txnRef,
            Instant.now(), meta
        );
    }
}
