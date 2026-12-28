"""
Reference (pure-Python) definition of the PayRecon fraud features.

This module is the single source of truth for feature semantics. Two other
implementations must produce identical values for the same inputs:

  * Spark (training):  payrecon_features/spark_features.py
  * Java  (serving):   payrecon-fraud-service/.../FraudFeatureExtractor.java

All three are checked against contracts/fraud_feature_parity_cases.json:
  * tests/test_feature_parity.py          -> this module
  * FraudFeatureParityTest.java           -> Java extractor
  * assert_spark_matches_contract(...)    -> Spark (runs at the start of training)

Feature order (ONNX input tensor "features", float32[batch, 4]):
  [0] velocity_5m             merchant events with event time in (t - 300000ms, t], including the current one
  [1] amount_deviation_ratio  amount / merchant baseline, rounded to 4 dp HALF_UP (baseline defaults to 500.00)
  [2] geo_ip_mismatch         1.0 if metadata geoIpMismatch == "true" (case-insensitive), else 0.0
  [3] high_risk_rail          1.0 for card-not-present PSP rails (STRIPE, ADYEN), else 0.0
"""
from __future__ import annotations

from decimal import ROUND_HALF_UP, Decimal, localcontext
from typing import Iterable, Mapping, Optional

FEATURE_ORDER = ("velocity_5m", "amount_deviation_ratio", "geo_ip_mismatch", "high_risk_rail")

VELOCITY_WINDOW_MS = 300_000
DEFAULT_BASELINE_AMOUNT = Decimal("500.00")
HIGH_RISK_RAILS = frozenset({"STRIPE", "ADYEN"})
AMOUNT_RATIO_QUANTUM = Decimal("0.0001")


def velocity_5m(event_ts_ms: int, prior_event_ts_ms: Iterable[int]) -> int:
    """Count merchant events in the rolling window (t - 5 min, t], including the current event.

    Events with a later event time than the current one are excluded, matching the
    Java scorer's Redis ZCOUNT(t - 299999, t) and the Spark rangeBetween(-299999, 0).
    """
    lower_exclusive = event_ts_ms - VELOCITY_WINDOW_MS
    return 1 + sum(1 for ts in prior_event_ts_ms if lower_exclusive < ts <= event_ts_ms)


def resolve_baseline(raw_baseline: Optional[str]) -> Decimal:
    """Merchant baseline amount; missing or non-positive values fall back to 500.00."""
    if raw_baseline is None or str(raw_baseline).strip() == "":
        return DEFAULT_BASELINE_AMOUNT
    parsed = Decimal(str(raw_baseline).strip())
    return parsed if parsed > 0 else DEFAULT_BASELINE_AMOUNT


def amount_deviation_ratio(amount: Decimal, raw_baseline: Optional[str]) -> Decimal:
    """amount / baseline rounded to 4 decimal places HALF_UP (same as Java BigDecimal.divide(b, 4, HALF_UP))."""
    baseline = resolve_baseline(raw_baseline)
    with localcontext() as ctx:
        ctx.prec = 50
        return (Decimal(amount) / baseline).quantize(AMOUNT_RATIO_QUANTUM, rounding=ROUND_HALF_UP)


def geo_ip_mismatch(raw_flag: Optional[str]) -> float:
    return 1.0 if raw_flag is not None and str(raw_flag).lower() == "true" else 0.0


def high_risk_rail(payment_rail: str) -> float:
    return 1.0 if payment_rail in HIGH_RISK_RAILS else 0.0


def compute_feature_vector(
    *,
    payment_rail: str,
    amount: Decimal,
    event_ts_ms: int,
    metadata: Mapping[str, str],
    prior_event_ts_ms: Iterable[int],
) -> dict:
    """Return the four features keyed by name (amount_deviation_ratio kept as an exact Decimal)."""
    return {
        "velocity_5m": velocity_5m(event_ts_ms, prior_event_ts_ms),
        "amount_deviation_ratio": amount_deviation_ratio(amount, metadata.get("merchantBaselineAmount")),
        "geo_ip_mismatch": geo_ip_mismatch(metadata.get("geoIpMismatch")),
        "high_risk_rail": high_risk_rail(payment_rail),
    }
