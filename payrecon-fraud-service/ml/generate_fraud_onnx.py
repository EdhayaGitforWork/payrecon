"""
Generates a valid ONNX (IR v8, ai.onnx.ml opset 1) TreeEnsembleRegressor
gradient-boosted decision tree model (identical operator emitted by XGBoost + onnxmltools)
at: src/main/resources/models/fraud-xgboost.onnx

Input tensor:  "features"          float32[batch, 4]
  [0] velocity_5m             (5-minute merchant txn count)
  [1] amount_deviation_ratio  (txn amount / merchant baseline)
  [2] geo_ip_mismatch         (0.0 or 1.0)
  [3] high_risk_rail          (0.0 or 1.0)

Output tensor: "fraud_probability" float32[batch, 1]
  Calibrated probability in [0, 1] via LOGISTIC post-transform over 3 boosted trees.
"""
import os
import struct


def encode_varint(value: int) -> bytes:
    if value < 0:
        value += 1 << 64
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            break
    return bytes(out)


def field_varint(field_num: int, val: int) -> bytes:
    return encode_varint((field_num << 3) | 0) + encode_varint(val)


def field_bytes(field_num: int, data: bytes) -> bytes:
    return encode_varint((field_num << 3) | 2) + encode_varint(len(data)) + data


def field_str(field_num: int, text: str) -> bytes:
    return field_bytes(field_num, text.encode("utf-8"))


def field_float(field_num: int, val: float) -> bytes:
    return encode_varint((field_num << 3) | 5) + struct.pack("<f", val)


def attr_string(name: str, val: str) -> bytes:
    # AttributeProto: name=1, s=4, type=20 (STRING=3)
    return field_str(1, name) + field_str(4, val) + field_varint(20, 3)


def attr_int(name: str, val: int) -> bytes:
    # AttributeProto: name=1, i=3, type=20 (INT=2)
    return field_str(1, name) + field_varint(3, val) + field_varint(20, 2)


def attr_floats(name: str, vals: list[float]) -> bytes:
    # AttributeProto: name=1, floats=7 (packed float32), type=20 (FLOATS=6)
    packed = b"".join(struct.pack("<f", v) for v in vals)
    return field_str(1, name) + field_bytes(7, packed) + field_varint(20, 6)


def attr_ints(name: str, vals: list[int]) -> bytes:
    # AttributeProto: name=1, ints=8 (packed varints), type=20 (INTS=7)
    packed = b"".join(encode_varint(v) for v in vals)
    return field_str(1, name) + field_bytes(8, packed) + field_varint(20, 7)


def attr_strings(name: str, vals: list[str]) -> bytes:
    # AttributeProto: name=1, strings=9 (repeated bytes), type=20 (STRINGS=8)
    body = field_str(1, name)
    for s in vals:
        body += field_str(9, s)
    body += field_varint(20, 8)
    return body


def make_value_info(name: str, elem_type: int, dims: list[int | str]) -> bytes:
    # TensorShapeProto: repeated Dimension dim = 1 (dim_value=1 or dim_param=2)
    shape_bytes = b""
    for d in dims:
        if isinstance(d, int):
            dim_msg = field_varint(1, d)
        else:
            dim_msg = field_str(2, d)
        shape_bytes += field_bytes(1, dim_msg)

    # TypeProto.Tensor: elem_type=1, shape=2
    tensor_type = field_varint(1, elem_type) + field_bytes(2, shape_bytes)
    # TypeProto: tensor_type=1
    type_proto = field_bytes(1, tensor_type)
    # ValueInfoProto: name=1, type=2
    return field_str(1, name) + field_bytes(2, type_proto)


def build_tree_ensemble_onnx() -> bytes:
    # 3 Boosted Decision Trees (XGBoost binary:logistic structure):
    # Base score logit = -2.20 (~0.10 baseline fraud probability)
    #
    # Tree 0 (amount_deviation_ratio, feature 1):
    #   node 0: f1 <= 3.0 -> left leaf 1 (-0.40) | right node 2: f1 <= 8.0 -> left leaf 3 (+1.10) | right leaf 4 (+2.40)
    # Tree 1 (velocity_5m, feature 0):
    #   node 0: f0 <= 25.0 -> left leaf 1 (-0.30) | right node 2: f0 <= 60.0 -> left leaf 3 (+1.00) | right leaf 4 (+2.20)
    # Tree 2 (geo_ip_mismatch feature 2 & high_risk_rail feature 3):
    #   node 0: f2 <= 0.5 -> left node 1 (f3 <= 0.5 -> leaf 3 (-0.25) | leaf 4 (+0.20))
    #                     -> right leaf 2 (+2.10)

    nodes_treeids =      [0, 0, 0, 0, 0,   1, 1, 1, 1, 1,   2, 2, 2, 2, 2]
    nodes_nodeids =      [0, 1, 2, 3, 4,   0, 1, 2, 3, 4,   0, 1, 2, 3, 4]
    nodes_featureids =   [1, 0, 1, 0, 0,   0, 0, 0, 0, 0,   2, 3, 0, 0, 0]
    nodes_values =       [3.0, 0.0, 8.0, 0.0, 0.0,
                          25.0, 0.0, 60.0, 0.0, 0.0,
                          0.5, 0.5, 0.0, 0.0, 0.0]
    nodes_modes =        ["BRANCH_LEQ", "LEAF", "BRANCH_LEQ", "LEAF", "LEAF",
                          "BRANCH_LEQ", "LEAF", "BRANCH_LEQ", "LEAF", "LEAF",
                          "BRANCH_LEQ", "BRANCH_LEQ", "LEAF", "LEAF", "LEAF"]
    nodes_truenodeids =  [1, 0, 3, 0, 0,   1, 0, 3, 0, 0,   1, 3, 0, 0, 0]
    nodes_falsenodeids = [2, 0, 4, 0, 0,   2, 0, 4, 0, 0,   2, 4, 0, 0, 0]
    nodes_hitrates =     [1.0] * 15
    nodes_missing_true = [0] * 15

    target_treeids =     [0, 0, 0,   1, 1, 1,   2, 2, 2]
    target_nodeids =     [1, 3, 4,   1, 3, 4,   2, 3, 4]
    target_ids =         [0] * 9
    target_weights =     [-0.40, 1.10, 2.40,
                          -0.30, 1.00, 2.20,
                           2.10, -0.25, 0.20]

    attrs = [
        attr_floats("base_values", [-2.20]),
        attr_int("n_targets", 1),
        attr_ints("nodes_falsenodeids", nodes_falsenodeids),
        attr_ints("nodes_featureids", nodes_featureids),
        attr_floats("nodes_hitrates", nodes_hitrates),
        attr_ints("nodes_missing_value_tracks_true", nodes_missing_true),
        attr_strings("nodes_modes", nodes_modes),
        attr_ints("nodes_nodeids", nodes_nodeids),
        attr_ints("nodes_treeids", nodes_treeids),
        attr_ints("nodes_truenodeids", nodes_truenodeids),
        attr_floats("nodes_values", nodes_values),
        attr_string("post_transform", "LOGISTIC"),
        attr_ints("target_ids", target_ids),
        attr_ints("target_nodeids", target_nodeids),
        attr_ints("target_treeids", target_treeids),
        attr_floats("target_weights", target_weights),
    ]

    # NodeProto: input=1, output=2, name=3, op_type=4, attribute=5, domain=7
    node = (
        field_str(1, "features")
        + field_str(2, "fraud_probability")
        + field_str(3, "xgboost_fraud_ensemble")
        + field_str(4, "TreeEnsembleRegressor")
        + b"".join(field_bytes(5, a) for a in attrs)
        + field_str(7, "ai.onnx.ml")
    )

    # GraphProto: node=1, name=2, input=11, output=12 (FLOAT=1)
    inp = make_value_info("features", 1, ["batch", 4])
    out = make_value_info("fraud_probability", 1, ["batch", 1])
    graph = (
        field_bytes(1, node)
        + field_str(2, "payrecon_xgboost_fraud_graph")
        + field_bytes(11, inp)
        + field_bytes(12, out)
    )

    # OperatorSetIdProto: domain=1, version=2
    opset_default = field_str(1, "") + field_varint(2, 17)
    opset_ml = field_str(1, "ai.onnx.ml") + field_varint(2, 1)

    # ModelProto: ir_version=1 (8), producer_name=2, producer_version=3, model_version=5, graph=7, opset_import=8
    model = (
        field_varint(1, 8)
        + field_str(2, "payrecon-xgboost-exporter")
        + field_str(3, "1.0.0")
        + field_varint(5, 1)
        + field_bytes(7, graph)
        + field_bytes(8, opset_default)
        + field_bytes(8, opset_ml)
    )
    return model


if __name__ == "__main__":
    script_dir = os.path.dirname(os.path.abspath(__file__))
    out_path = os.path.normpath(os.path.join(script_dir, "..", "src", "main", "resources", "models", "fraud-xgboost.onnx"))
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    data = build_tree_ensemble_onnx()
    with open(out_path, "wb") as f:
        f.write(data)
    print(f"Wrote ONNX GBDT model ({len(data)} bytes) to {out_path}")
