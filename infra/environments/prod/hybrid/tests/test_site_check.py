import importlib.util
import os
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import MagicMock, Mock, patch
from urllib.error import HTTPError, URLError


SOURCE = Path(__file__).parents[1] / "lambda" / "site_check.py"
URL = "https://urlio.example.com/"


def rule(eks_weight, onprem_weight):
    return {
        "Rules": [
            {
                "Actions": [
                    {
                        "Type": "forward",
                        "ForwardConfig": {
                            "TargetGroups": [
                                {"TargetGroupArn": "onprem", "Weight": onprem_weight},
                                {"TargetGroupArn": "eks", "Weight": eks_weight},
                            ]
                        },
                    }
                ]
            }
        ]
    }


def health(*states):
    return {"TargetHealthDescriptions": [{"TargetHealth": {"State": s}} for s in states]}


class SiteCheckTest(unittest.TestCase):
    def setUp(self):
        self.elbv2 = Mock()
        boto3 = types.ModuleType("boto3")
        boto3.client = Mock(return_value=self.elbv2)
        spec = importlib.util.spec_from_file_location("site_check", SOURCE)
        self.site_check = importlib.util.module_from_spec(spec)
        with patch.dict(sys.modules, {"boto3": boto3}):
            spec.loader.exec_module(self.site_check)

        self.env = patch.dict(
            os.environ, {"SITE_URL": URL, "TIMEOUT_SECONDS": "5", "RULE_ARN": "rule"}
        )
        self.env.start()
        self.addCleanup(self.env.stop)
        self.targets = {"eks": health("healthy", "healthy"), "onprem": health("healthy")}
        self.elbv2.describe_rules.return_value = rule(100, 0)
        self.elbv2.describe_target_health.side_effect = (
            lambda TargetGroupArn: self.targets[TargetGroupArn]
        )

    def response(self, status):
        response = MagicMock()
        response.status = status
        response.__enter__.return_value = response
        return response

    def test_ok_returns_status(self):
        with patch.object(self.site_check, "urlopen", return_value=self.response(200)) as urlopen:
            result = self.site_check.lambda_handler({}, None)

        self.assertEqual(result, {"status": 200})
        request = urlopen.call_args.args[0]
        self.assertEqual(request.full_url, URL)
        self.assertEqual(urlopen.call_args.kwargs["timeout"], 5.0)
        self.elbv2.describe_target_health.assert_called_once_with(TargetGroupArn="eks")

    def test_skips_when_serving_group_has_no_healthy_targets(self):
        # 아침에 허브만 켜져 온프렘은 healthy 인데 트래픽은 EKS 100 인 상태
        self.targets = {"eks": health(), "onprem": health("healthy", "healthy")}
        with patch.object(self.site_check, "urlopen") as urlopen:
            result = self.site_check.lambda_handler({}, None)

        self.assertEqual(result, {"skipped": True})
        urlopen.assert_not_called()

    def test_checks_onprem_when_traffic_switched(self):
        self.elbv2.describe_rules.return_value = rule(0, 100)
        self.targets = {"eks": health(), "onprem": health("healthy", "unhealthy")}
        with patch.object(self.site_check, "urlopen", return_value=self.response(200)) as urlopen:
            self.site_check.lambda_handler({}, None)

        urlopen.assert_called_once()
        self.elbv2.describe_target_health.assert_called_once_with(TargetGroupArn="onprem")

    def test_server_error_raises(self):
        error = HTTPError(URL, 504, "Gateway Timeout", {}, None)
        with patch.object(self.site_check, "urlopen", side_effect=error):
            with self.assertRaisesRegex(RuntimeError, "returned 504"):
                self.site_check.lambda_handler({}, None)

    def test_unreachable_raises(self):
        with patch.object(self.site_check, "urlopen", side_effect=URLError("timed out")):
            with self.assertRaisesRegex(RuntimeError, "unreachable"):
                self.site_check.lambda_handler({}, None)

    def test_timeout_raises(self):
        with patch.object(self.site_check, "urlopen", side_effect=TimeoutError("timed out")):
            with self.assertRaisesRegex(RuntimeError, "unreachable"):
                self.site_check.lambda_handler({}, None)

    def test_client_error_raises(self):
        error = HTTPError(URL, 404, "Not Found", {}, None)
        with patch.object(self.site_check, "urlopen", side_effect=error):
            with self.assertRaisesRegex(RuntimeError, "returned 404"):
                self.site_check.lambda_handler({}, None)


if __name__ == "__main__":
    unittest.main()
