"""
Offline Training Pipeline for PayRecon Fraud Detection (XGBoost -> ONNX).
Trains a binary:logistic XGBoost classifier on historical B2B transaction features
and exports to src/main/resources/models/fraud-xgboost.onnx for low-latency Java ONNX Runtime inference.

Usage (requires xgboost, scikit-learn, onnxmltools):
    python train_fraud_xgboost.py --input s3://c1-payrecon-lakehouse/fraud_features.parquet
"""
import argparse


def train_and_export(input_path: str, output_path: str) -> None:
    import pandas as pd
    import xgboost as xgb
    from onnxmltools import convert_xgboost
    from onnxmltools.convert.common.data_types import FloatTensorType

    df = pd.read_parquet(input_path)
    feature_cols = ["velocity_5m", "amount_deviation_ratio", "geo_ip_mismatch", "high_risk_rail"]
    X = df[feature_cols].astype("float32")
    y = df["is_fraud"].astype("int32")

    model = xgb.XGBClassifier(
        n_estimators=100,
        max_depth=4,
        learning_rate=0.08,
        objective="binary:logistic",
        eval_metric="aucpr",
        random_state=42,
    )
    model.fit(X, y)

    initial_types = [("features", FloatTensorType([None, len(feature_cols)]))]
    onnx_model = convert_xgboost(model, initial_types=initial_types, target_opset=17)
    with open(output_path, "wb") as f:
        f.write(onnx_model.SerializeToString())
    print(f"Exported XGBoost ONNX model to {output_path}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True)
    parser.add_argument("--output", default="../src/main/resources/models/fraud-xgboost.onnx")
    args = parser.parse_args()
    train_and_export(args.input, args.output)
