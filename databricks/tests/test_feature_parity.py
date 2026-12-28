"""
Feature parity tests for the pure-Python reference implementation.

Runs with the standard library only:
    python -m unittest discover -s databricks/tests -v
"""
import json
import sys
import unittest
from decimal import Decimal
from pathlib import Path

DATABRICKS_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(DATABRICKS_ROOT))

from payrecon_features.features import (  # noqa: E402
    FEATURE_ORDER,
    VELOCITY_WINDOW_MS,
    compute_feature_vector,
)

CONTRACT_PATH = DATABRICKS_ROOT / "contracts" / "fraud_feature_parity_cases.json"


class FeatureContractTest(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.contract = json.loads(CONTRACT_PATH.read_text(encoding="utf-8"))

    def test_contract_metadata_matches_reference_constants(self):
        self.assertEqual(tuple(self.contract["featureOrder"]), FEATURE_ORDER)
        self.assertEqual(self.contract["velocityWindowMs"], VELOCITY_WINDOW_MS)

    def test_contract_merchants_are_unique_so_spark_windows_do_not_overlap(self):
        merchants = [c["merchantId"] for c in self.contract["cases"]]
        self.assertEqual(len(merchants), len(set(merchants)))

    def test_reference_features_match_every_contract_case(self):
        for case in self.contract["cases"]:
            with self.subTest(case=case["name"]):
                actual = compute_feature_vector(
                    payment_rail=case["rail"],
                    amount=Decimal(case["amount"]),
                    event_ts_ms=int(case["eventTsMs"]),
                    metadata=case["metadata"],
                    prior_event_ts_ms=case["priorEventTsMs"],
                )
                expected = case["expected"]
                self.assertEqual(actual["velocity_5m"], expected["velocity_5m"])
                self.assertEqual(actual["amount_deviation_ratio"], Decimal(expected["amount_deviation_ratio"]))
                self.assertEqual(actual["geo_ip_mismatch"], expected["geo_ip_mismatch"])
                self.assertEqual(actual["high_risk_rail"], expected["high_risk_rail"])


if __name__ == "__main__":
    unittest.main()
