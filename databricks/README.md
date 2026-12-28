# PayRecon Databricks Pipelines & Feature Parity Contract

This folder houses PayRecon's **Databricks Lakehouse & MLflow** jobs along with the shared feature parity contract that keeps offline Spark training aligned with online Java ONNX scoring.

## Contents

| Path | Purpose |
| :--- | :--- |
| `contracts/fraud_feature_parity_cases.json` | Single source of truth for the 4 fraud features (`velocity_5m`, `amount_deviation_ratio`, `geo_ip_mismatch`, `high_risk_rail`). |
| `payrecon_features/features.py` | Pure-Python reference implementation tested in CI with zero external dependencies. |
| `payrecon_features/spark_features.py` | PySpark rolling event-time window (`rangeBetween(-299999, 0)`) + `assert_spark_matches_contract()` training gate. |
| `notebooks/01_kafka_reconciliation_to_delta.py` | Structured Streaming from AWS MSK (`payments.mismatched`) into Delta Lake using idempotent `MERGE INTO` on `break_id` + `OPTIMIZE ... ZORDER BY (merchant_id)`. |
| `notebooks/02_train_fraud_xgboost_mlflow.py` | Databricks + MLflow XGBoost training job with `scale_pos_weight`, PR-AUC evaluation, parity gate, and ONNX export (`fraud-xgboost.onnx`). |
| `tests/test_feature_parity.py` | Python unit test verifying the reference contract (`python -m unittest discover -s databricks/tests -v`). |

## Running Parity Checks Locally

```powershell
# 1. Python reference contract check
python -m unittest discover -s databricks/tests -v

# 2. Java online extractor parity check (against the exact same JSON contract)
.\mvnw.cmd test -pl payrecon-fraud-service -Dtest=FraudFeatureParityTest
```
