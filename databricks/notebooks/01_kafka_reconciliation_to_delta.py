# Databricks notebook source
# MAGIC %md
# MAGIC # PayRecon: Kafka Reconciliation Streams -> Delta Lake (Idempotent MERGE)
# MAGIC
# MAGIC Streams `payments.reconciled`, `payments.mismatched`, and `cases.resolved` from AWS MSK (Kafka)
# MAGIC into Unity Catalog Delta Lake tables for break-trend reporting, fee-leakage dashboards,
# MAGIC and AI triage accuracy monitoring.
# MAGIC
# MAGIC **Production issue resolved:**
# MAGIC Plain Structured Streaming `append` writes duplicated reconciliation break rows during Kafka
# MAGIC consumer group rebalances (at-least-once delivery). This job uses:
# MAGIC 1. Event-time watermark + `dropDuplicates(["event_id"])` per micro-batch.
# MAGIC 2. `foreachBatch` with Delta `MERGE INTO` keyed on `event_id` so replayed events are idempotent.
# MAGIC 3. Scheduled `OPTIMIZE ... ZORDER BY (merchant_id)` to compact small files and speed up merchant queries.

# COMMAND ----------

from delta.tables import DeltaTable
from pyspark.sql import DataFrame
from pyspark.sql import functions as F
from pyspark.sql import types as T

KAFKA_BOOTSTRAP = dbutils.widgets.get("kafka_bootstrap_servers")
CATALOG = dbutils.widgets.get("unity_catalog")  # e.g. payrecon_prod
CHECKPOINT_ROOT = dbutils.widgets.get("checkpoint_root")  # e.g. s3://c1-payrecon-lakehouse/checkpoints

BREAK_SCHEMA = T.StructType([
    T.StructField("breakId", T.StringType(), False),
    T.StructField("caseId", T.StringType(), False),
    T.StructField("merchantId", T.StringType(), False),
    T.StructField("transactionReference", T.StringType(), False),
    T.StructField("expectedAmount", T.DecimalType(18, 4), False),
    T.StructField("actualAmount", T.DecimalType(18, 4), False),
    T.StructField("varianceAmount", T.DecimalType(18, 4), False),
    T.StructField("reason", T.StringType(), False),
    T.StructField("rail", T.StringType(), False),
    T.StructField("details", T.StringType(), True),
    T.StructField("detectedAt", T.TimestampType(), False),
])

TARGET_TABLE = f"{CATALOG}.silver.reconciliation_breaks"

# COMMAND ----------

spark.sql(f"""
CREATE TABLE IF NOT EXISTS {TARGET_TABLE} (
    break_id              STRING NOT NULL,
    case_id               STRING NOT NULL,
    merchant_id           STRING NOT NULL,
    transaction_reference STRING NOT NULL,
    expected_amount       DECIMAL(18,4),
    actual_amount         DECIMAL(18,4),
    variance_amount       DECIMAL(18,4),
    reason                STRING,
    rail                  STRING,
    details               STRING,
    detected_at           TIMESTAMP,
    ingested_at           TIMESTAMP
)
USING DELTA
PARTITIONED BY (rail)
TBLPROPERTIES ('delta.autoOptimize.optimizeWrite' = 'true')
""")

# COMMAND ----------

def upsert_breaks_microbatch(batch_df: DataFrame, batch_id: int) -> None:
    """Idempotent Delta MERGE keyed on break_id to eliminate duplicate rows after Kafka rebalances."""
    deduped = batch_df.dropDuplicates(["break_id"])
    target = DeltaTable.forName(spark, TARGET_TABLE)

    (
        target.alias("t")
        .merge(deduped.alias("s"), "t.break_id = s.break_id")
        .whenNotMatchedInsertAll()
        .execute()
    )

# COMMAND ----------

raw_stream = (
    spark.readStream.format("kafka")
    .option("kafka.bootstrap.servers", KAFKA_BOOTSTRAP)
    .option("subscribe", "payments.mismatched")
    .option("startingOffsets", "latest")
    .option("kafka.security.protocol", "SSL")
    .load()
)

parsed_breaks = (
    raw_stream
    .select(F.from_json(F.col("value").cast("string"), BREAK_SCHEMA).alias("b"))
    .select(
        F.col("b.breakId").alias("break_id"),
        F.col("b.caseId").alias("case_id"),
        F.col("b.merchantId").alias("merchant_id"),
        F.col("b.transactionReference").alias("transaction_reference"),
        F.col("b.expectedAmount").alias("expected_amount"),
        F.col("b.actualAmount").alias("actual_amount"),
        F.col("b.varianceAmount").alias("variance_amount"),
        F.col("b.reason").alias("reason"),
        F.col("b.rail").alias("rail"),
        F.col("b.details").alias("details"),
        F.col("b.detectedAt").alias("detected_at"),
        F.current_timestamp().alias("ingested_at"),
    )
    .withWatermark("detected_at", "15 minutes")
    .dropDuplicates(["break_id"])
)

query = (
    parsed_breaks.writeStream
    .foreachBatch(upsert_breaks_microbatch)
    .option("checkpointLocation", f"{CHECKPOINT_ROOT}/reconciliation_breaks")
    .trigger(processingTime="30 seconds")
    .start()
)

# COMMAND ----------
# MAGIC %md
# MAGIC ### Scheduled Maintenance (Compaction + Z-Order)
# MAGIC Run nightly via Databricks Workflow to compact small streaming files and accelerate per-merchant analytics:
# MAGIC ```sql
# MAGIC OPTIMIZE payrecon_prod.silver.reconciliation_breaks
# MAGIC ZORDER BY (merchant_id, detected_at);
# MAGIC ```
