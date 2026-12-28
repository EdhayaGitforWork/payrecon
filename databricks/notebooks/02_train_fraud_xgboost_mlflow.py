# Databricks notebook source
# MAGIC %md
# MAGIC # PayRecon: Fraud XGBoost Training Pipeline (Databricks + MLflow -> ONNX)
# MAGIC
# MAGIC Trains the `binary:logistic` XGBoost fraud scoring model from Delta Lake historical transactions,
# MAGIC logs metrics/artifacts to MLflow, and exports `fraud-xgboost.onnx` for sub-millisecond Java ONNX Runtime inference.
# MAGIC
# MAGIC **Production issue resolved (training-serving skew):**
# MAGIC Offline Spark features previously used fixed clock windows on processing time, while the online Java
# MAGIC `FraudFeatureExtractor` used a rolling 5-minute window, causing false positives in production.
# MAGIC This notebook:
# MAGIC 1. Imports `add_fraud_features()` from `payrecon_features.spark_features` (rolling event-time `rangeBetween(-299999, 0)`).
# MAGIC 2. Runs `assert_spark_matches_contract(spark, cases)` BEFORE training so any Spark/Java drift fails the job immediately.
# MAGIC 3. Handles ~0.1% class imbalance via `scale_pos_weight` and evaluates on Precision-Recall AUC (`aucpr`).

# COMMAND ----------

import json
from pathlib import Path

import mlflow
import xgboost as xgb
from onnxmltools import convert_xgboost
from onnxmltools.convert.common.data_types import FloatTensorType
from sklearn.metrics import average_precision_score
from sklearn.model_selection import train_test_split

from payrecon_features.features import FEATURE_ORDER
from payrecon_features.spark_features import add_fraud_features, assert_spark_matches_contract

CATALOG = dbutils.widgets.get("unity_catalog")  # e.g. payrecon_prod
CONTRACT_PATH = Path(dbutils.widgets.get("contract_path"))  # databricks/contracts/fraud_feature_parity_cases.json
ONNX_OUTPUT_PATH = dbutils.widgets.get("onnx_output_path")  # e.g. /Volumes/payrecon_prod/models/fraud-xgboost.onnx

# COMMAND ----------
# Step 1: Hard Training-Serving Parity Gate (fails job if Spark diverges from Java contract)

contract = json.loads(CONTRACT_PATH.read_text(encoding="utf-8"))
assert_spark_matches_contract(spark, contract["cases"])
print(f"Feature parity gate PASSED across {len(contract['cases'])} contract cases.")

# COMMAND ----------
# Step 2: Point-in-time feature generation from Delta Lake (past-only event-time windows)

raw_txns = spark.table(f"{CATALOG}.silver.payment_transactions")
labels = spark.table(f"{CATALOG}.silver.fraud_labels").select("event_id", "is_fraud")

feature_df = (
    add_fraud_features(raw_txns)
    .join(labels, on="event_id", how="inner")
    .select(*FEATURE_ORDER, "is_fraud")
)

pdf = feature_df.toPandas()
X = pdf[list(FEATURE_ORDER)].astype("float32")
y = pdf["is_fraud"].astype("int32")

X_train, X_val, y_train, y_val = train_test_split(X, y, test_size=0.2, stratify=y, random_state=42)

# Handle heavy fraud class imbalance (~0.1% positive rate)
neg_count = int((y_train == 0).sum())
pos_count = max(1, int((y_train == 1).sum()))
scale_pos_weight = neg_count / pos_count

# COMMAND ----------
# Step 3: Train XGBoost, track in MLflow, and export ONNX artifact for payrecon-fraud-service

mlflow.set_experiment("/Shared/PayRecon/fraud-xgboost")

with mlflow.start_run(run_name="xgboost-fraud-onnx"):
    params = {
        "n_estimators": 100,
        "max_depth": 4,
        "learning_rate": 0.08,
        "objective": "binary:logistic",
        "eval_metric": "aucpr",
        "scale_pos_weight": scale_pos_weight,
        "random_state": 42,
    }
    mlflow.log_params(params)

    model = xgb.XGBClassifier(**params)
    model.fit(X_train, y_train, eval_set=[(X_val, y_val)], verbose=False)

    val_probs = model.predict_proba(X_val)[:, 1]
    pr_auc = float(average_precision_score(y_val, val_probs))
    mlflow.log_metric("val_pr_auc", pr_auc)
    mlflow.log_metric("scale_pos_weight", scale_pos_weight)

    # Export to ONNX (exact tensor name "features", float32[None, 4] expected by FraudScoringEngine.java)
    initial_types = [("features", FloatTensorType([None, len(FEATURE_ORDER)]))]
    onnx_model = convert_xgboost(model, initial_types=initial_types, target_opset=17)

    with open(ONNX_OUTPUT_PATH, "wb") as f:
        f.write(onnx_model.SerializeToString())

    mlflow.log_artifact(ONNX_OUTPUT_PATH, artifact_path="onnx")
    print(f"Logged XGBoost model (PR-AUC={pr_auc:.4f}) and exported ONNX to {ONNX_OUTPUT_PATH}")
