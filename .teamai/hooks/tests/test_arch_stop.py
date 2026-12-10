"""arch_stop.py(세션 끝 아키텍처 검사) 테스트. 가짜 gradle 스크립트로 돌린다.
실행: python3 -m unittest discover -s .teamai/hooks/tests -p 'test_arch_stop.py'"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, ".."))
import arch_stop  # noqa: E402
import lib  # noqa: E402

FAKE_GRADLE = """#!/usr/bin/env bash
echo "run" >> "$(dirname "$0")/runs.log"
mode="$(cat "$(dirname "$0")/mode" 2>/dev/null)"
case "$mode" in
  fail)
    echo "ModuleArchitectureTest > modulesAreFreeOfCycles() FAILED"
    echo "Architecture Violation [Priority: MEDIUM] - Rule 'slices matching 'com.example.(*)..' should be free of cycles' was violated (1 times):"
    echo "Method <com.example.order.OrderService.pay()> calls method <com.example.payment.PayService.x()> in (OrderService.java:12)"
    echo "token=abcdefgh12345678"
    echo "BUILD FAILED"
    exit 1 ;;
  nplusone)
    echo "OrderQueryCountTest > listOrders() FAILED"
    echo "    java.lang.AssertionError: N+1 의심: 쿼리 11번(상한 3번)"
    echo "BUILD FAILED"
    exit 1 ;;
  slow) sleep 5; exit 0 ;;
  *) echo "BUILD SUCCESSFUL"; exit 0 ;;
esac
"""


class SecretMaskingTest(unittest.TestCase):
    def test_masks_observability_collection_key(self):
        self.assertEqual(lib.mask("collection tai_o_" + "a" * 48), "collection [REDACTED]")


class ArchStopTest(unittest.TestCase):

    def setUp(self):
        self.root = os.path.realpath(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root, True)
        self.git("init", "-q")
        self.git("config", "user.email", "t@example.com")
        self.git("config", "user.name", "t")
        self.write(".teamai/standards.md",
                   "```teamai-architecture\ntype: modules\nbasePackage: com.example\ncheckTimeout: 2\n```\n")
        self.write("app/src/test/java/com/example/architecture/ModuleArchitectureTest.java", "class X {}\n")
        self.write("app/src/main/java/com/example/order/OrderService.java", "class OrderService {}\n")
        self.write("app/gradlew", FAKE_GRADLE)
        os.chmod(os.path.join(self.root, "app/gradlew"), 0o755)
        self.write(".gitignore", ".teamai/arch-state/\n.teamai/git-state/\n.teamai/outbox.jsonl\napp/runs.log\napp/mode\n")
        self.git("add", ".")
        self.git("commit", "-q", "-m", "init")
        self.session = "s-1"
        lib.save_git_baseline(self.root, self.session)
        env = {"TEAMAI_KEY": "tai_m_test", "TEAMAI_URL": "http://127.0.0.1:9"}
        patcher = mock.patch.dict(os.environ, env)
        patcher.start()
        self.addCleanup(patcher.stop)
        os.environ.pop("TEAMAI_ARCH_CHECK", None)
        os.environ.pop("TEAMAI_ARCH_TIMEOUT", None)

    def git(self, *args):
        subprocess.run(["git", *args], cwd=self.root, check=True, capture_output=True)

    def write(self, rel, text):
        path = os.path.join(self.root, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)

    def mode(self, value):
        self.write("app/mode", value)

    def runs(self):
        try:
            with open(os.path.join(self.root, "app/runs.log"), encoding="utf-8") as f:
                return len(f.read().splitlines())
        except OSError:
            return 0

    def stop(self, active=False):
        return arch_stop.handle({"session_id": self.session, "stop_hook_active": active}, self.root)

    def outbox(self):
        try:
            with open(os.path.join(self.root, ".teamai/outbox.jsonl"), encoding="utf-8") as f:
                return [json.loads(line) for line in f if line.strip()]
        except OSError:
            return []

    def edit_java(self, text):
        self.write("app/src/main/java/com/example/order/OrderService.java", text)

    def test_skips_without_java_change(self):
        self.write("README.md", "docs\n")
        self.assertIsNone(self.stop())
        self.assertEqual(self.runs(), 0)

    def test_skips_without_generated_check_test(self):
        os.remove(os.path.join(self.root, "app/src/test/java/com/example/architecture/ModuleArchitectureTest.java"))
        self.edit_java("class OrderService { int a; }\n")
        self.assertIsNone(self.stop())
        self.assertEqual(self.runs(), 0)

    def test_pass_records_result_in_outbox_when_server_is_down(self):
        self.edit_java("class OrderService { int a; }\n")
        self.assertIsNone(self.stop())
        self.assertEqual(self.runs(), 1)
        sent = [e for e in self.outbox() if e.get("event") == "ArchCheck"]
        self.assertEqual(len(sent), 1)
        self.assertEqual(sent[0]["archCheck"]["result"], "passed")
        self.assertEqual(sent[0]["sessionId"], self.session)
        self.assertIn("durationMs", sent[0]["archCheck"])

    def test_failure_blocks_with_rule_and_file_and_masks_secrets(self):
        self.mode("fail")
        self.edit_java("class OrderService { int a; }\n")
        out = self.stop()
        self.assertEqual(out["decision"], "block")
        self.assertIn("should be free of cycles", out["reason"])
        self.assertIn("OrderService.java", out["reason"])
        self.assertNotIn("ModuleArchitectureTest.java", out["reason"])
        sent = self.outbox()[-1]["archCheck"]
        self.assertEqual(sent["result"], "failed")
        self.assertIn("OrderService.java", sent["summary"])
        self.assertNotIn("abcdefgh12345678", json.dumps(self.outbox()))

    def test_query_count_failure_is_marked_n_plus_one(self):
        self.mode("nplusone")
        self.edit_java("class OrderService { int a; }\n")
        out = self.stop()
        self.assertEqual(out["decision"], "block")
        self.assertIn("N+1 의심: 쿼리 11번(상한 3번)", out["reason"])
        sent = self.outbox()[-1]["archCheck"]
        self.assertEqual(sent["result"], "failed")
        self.assertEqual(sent["kind"], "n-plus-one")

    def test_plain_failure_has_no_kind(self):
        self.mode("fail")
        self.edit_java("class OrderService { int a; }\n")
        self.stop()
        self.assertNotIn("kind", self.outbox()[-1]["archCheck"])

    def test_same_change_is_not_checked_again(self):
        self.edit_java("class OrderService { int a; }\n")
        self.stop()
        self.assertIsNone(self.stop())
        self.assertIsNone(self.stop(active=True))
        self.assertEqual(self.runs(), 1)
        self.edit_java("class OrderService { int b; }\n")
        self.stop()
        self.assertEqual(self.runs(), 2)

    def test_blocks_at_most_twice_then_records_failure_and_lets_stop(self):
        self.mode("fail")
        self.edit_java("class OrderService { int a; }\n")
        self.assertEqual(self.stop()["decision"], "block")
        self.edit_java("class OrderService { int b; }\n")
        self.assertEqual(self.stop(active=True)["decision"], "block")
        self.edit_java("class OrderService { int c; }\n")
        third = self.stop(active=True)
        self.assertNotIn("decision", third)
        self.assertIn("실패로 기록", third["systemMessage"])
        self.assertEqual(self.runs(), 3)
        self.assertEqual([e["archCheck"]["result"] for e in self.outbox()], ["failed"] * 3)

    def test_timeout_is_recorded_and_does_not_block(self):
        self.mode("slow")
        self.edit_java("class OrderService { int a; }\n")
        out = self.stop()
        self.assertNotIn("decision", out)
        self.assertIn("시간 초과", out["systemMessage"])
        self.assertEqual(self.outbox()[-1]["archCheck"]["result"], "timeout")

    def test_antigravity_timeout_is_shown_at_next_prompt(self):
        # Antigravity Stop은 화면 알림 칸이 없어 아무것도 내지 않고, 다음 질문 때 띄울 알림으로 모아 둔다.
        self.mode("slow")
        self.edit_java("class OrderService { int a; }\n")
        with mock.patch.dict(os.environ, {"TEAMAI_AGENT": "antigravity"}):
            out = arch_stop.handle({"conversationId": self.session}, self.root)
        self.assertIsNone(out)
        self.assertEqual(self.outbox()[-1]["archCheck"]["result"], "timeout")
        notices = lib.agy_notice_take(self.root)
        self.assertEqual(len(notices), 1)
        self.assertIn("시간 초과", notices[0])

    def test_check_command_from_architecture_block(self):
        self.write(".teamai/standards.md",
                   "```teamai-architecture\ntype: modules\nbasePackage: com.example\n"
                   "checkCommand: bash app/gradlew\n```\n")
        self.git("add", ".teamai/standards.md")
        self.git("commit", "-q", "-m", "cmd")
        self.edit_java("class OrderService { int a; }\n")
        self.assertIsNone(self.stop())
        self.assertEqual(self.runs(), 1)

    def test_default_command_runs_only_check_tests(self):
        config = {"basePackage": "com.example"}
        command, cwd = arch_stop.check_command(config, self.root, os.path.join(self.root, "app"))
        self.assertEqual(command, "./gradlew test --tests 'com.example.architecture.*'")
        self.assertEqual(cwd, os.path.join(self.root, "app"))

    def test_can_be_turned_off(self):
        self.edit_java("class OrderService { int a; }\n")
        with mock.patch.dict(os.environ, {"TEAMAI_ARCH_CHECK": "0"}):
            self.assertIsNone(self.stop())
        self.write(".teamai/local.json", '{"archCheck": false}')
        self.assertIsNone(self.stop())
        self.assertEqual(self.runs(), 0)


if __name__ == "__main__":
    unittest.main()
