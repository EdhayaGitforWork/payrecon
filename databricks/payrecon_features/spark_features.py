"""
Spark implementation of the PayRecon fraud features (used by the Databricks training job).

Must match payrecon_features/features.py exactly. assert_spark_matches_contract() runs the
shared contract cases through this code and fails training if any value differs.

Input columns expected by add_fraud_features():
  event_id (string), merchant_id (string), payment_rail (string),
  amount (decimal), event_ts (timestamp), metadata (map<string,string>)
"""
from __future__ import annotations

from decimal import Decimal
from typing import Iterable, Mapping

from pyspark.sql import DataFrame, SparkSession, Window
from pyspark.sql import functions as F
from pyspark.sql import types as T

from .features import (
    DEFAULT_BASELINE_AMOUNT,
    FEATURE_ORDER,
    HIGH_RISK_RAILS,
    VELOCITY_WINDOW_MS,
    compute_feature_vector,
)

# Wide enough to keep inputs exact (e.g. 0.00025) and leave Spark ~14 dp of division scale.
MONEY_TYPE = T.DecimalType(24, 8)


def add_fraud_features(df: DataFrame) -> DataFrame:
    """Append the four fraud features using point-in-time (past-only) event-time windows."""
    # Rolling window (t - 5 min, t] in event time, including the current row.
    # rangeBetween(-(W - 1), 0) over integer millis == Java ZCOUNT(t - 299999, t).
    velocity_window = (
        Window.partitionBy("merchant_id")
        .orderBy(F.col("event_ts_ms"))
        .rangeBetween(-(VELOCITY_WINDOW_MS - 1), 0)
    )

    raw_baseline = F.col("metadata").getItem("merchantBaselineAmount").cast(MONEY_TYPE)
    baseline = F.when(raw_baseline.isNull() | (raw_baseline <= 0), F.lit(str(DEFAULT_BASELINE_AMOUNT)).cast(MONEY_TYPE)).otherwise(raw_baseline)

    return (
        df.withColumn("event_ts_ms", F.unix_millis(F.col("event_ts")))
        .withColumn("velocity_5m", F.count(F.lit(1)).over(velocity_window).cast("double"))
        # Spark round() is HALF_UP, matching Java BigDecimal.divide(b, 4, HALF_UP)
        .withColumn("amount_deviation_ratio", F.round(F.col("amount").cast(MONEY_TYPE) / baseline, 4))
        .withColumn(
            "geo_ip_mismatch",
            F.when(F.lower(F.col("metadata").getItem("geoIpMismatch")) == "true", F.lit(1.0)).otherwise(F.lit(0.0)),
        )
        .withColumn(
            "high_risk_rail",
            F.when(F.col("payment_rail").isin(*sorted(HIGH_RISK_RAILS)), F.lit(1.0)).otherwise(F.lit(0.0)),
        )
    )


def _contract_rows(cases: Iterable[Mapping]) -> list[tuple]:
    rows = []
    for case in cases:
        merchant = case["merchantId"]
        rail = case["rail"]
        for i, ts in enumerate(case["priorEventTsMs"]):
            rows.append((f"{case['name']}::prior-{i}", merchant, rail, Decimal("1.00"), int(ts), {}))
        rows.append((f"{case['name']}::target", merchant, rail, Decimal(case["amount"]), int(case["eventTsMs"]), dict(case["metadata"])))
    return rows


def assert_spark_matches_contract(spark: SparkSession, cases: list[Mapping]) -> None:
    """Fail fast if Spark features differ from the shared contract (training-serving skew gate)."""
    schema = T.StructType([
        T.StructField("event_id", T.StringType(), False),
        T.StructField("merchant_id", T.StringType(), False),
        T.StructField("payment_rail", T.StringType(), False),
        T.StructField("amount", MONEY_TYPE, False),
        T.StructField("event_ts_ms_input", T.LongType(), False),
        T.StructField("metadata", T.MapType(T.StringType(), T.StringType()), False),
    ])
    df = spark.createDataFrame(_contract_rows(cases), schema=schema).withColumn(
        "event_ts", F.timestamp_millis(F.col("event_ts_ms_input"))
    )

    actual = {
        row["event_id"].split("::")[0]: row
        for row in add_fraud_features(df).filter(F.col("event_id").endswith("::target")).collect()
    }

    mismatches = []
    for case in cases:
        reference = compute_feature_vector(
            payment_rail=case["rail"],
            amount=Decimal(case["amount"]),
            event_ts_ms=int(case["eventTsMs"]),
            metadata=case["metadata"],
            prior_event_ts_ms=case["priorEventTsMs"],
        )
        row = actual[case["name"]]
        for feature in FEATURE_ORDER:
            expected = case["expected"][feature]
            got = row[feature]
            if feature == "amount_deviation_ratio":
                ok = Decimal(str(got)).quantize(Decimal("0.0001")) == Decimal(expected) == reference[feature]
            else:
                ok = float(got) == float(expected) == float(reference[feature])
            if not ok:
                mismatches.append(f"{case['name']}.{feature}: spark={got} contract={expected} reference={reference[feature]}")

    if mismatches:
        raise AssertionError("Spark fraud features drifted from the shared contract:\n" + "\n".join(mismatches))
