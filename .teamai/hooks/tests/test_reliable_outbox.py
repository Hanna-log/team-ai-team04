"""send.sh + 임시 Git 저장소 + 루프백 HTTP로 아웃박스 전송을 검증한다."""

import http.server
import json
import os
from pathlib import Path
import signal
import subprocess
import tempfile
import threading
import unittest


SEND = Path(__file__).resolve().parents[1] / "send.sh"


class OutboxTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        temp = directory.name
        self.root = Path(temp)
        subprocess.run(["git", "init", "-q", temp], check=True)
        local = self.root / ".teamai"
        local.mkdir()
        (local / "key").write_text("tai_m_test\n")
        self.outbox = local / "outbox.jsonl"
        self.rejected = local / "outbox.jsonl.rejected"
        self.requests = []
        self.response = lambda path, events: (202, {})
        fixture = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_POST(self):
                body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                events = body if isinstance(body, list) else [body]
                fixture.requests.append((self.path, events))
                code, response = fixture.response(self.path, events)
                self.send_response(code)
                self.end_headers()
                try:
                    self.wfile.write(json.dumps(response).encode())
                except BrokenPipeError:
                    pass

            def log_message(self, *args):
                pass

        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.addCleanup(server.server_close)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.shutdown)
        self.config = local / "local.json"
        self.config.write_text(json.dumps({
            "serverUrl": f"http://127.0.0.1:{server.server_port}",
            "summary": False,
        }))

    def start_hook(self, session):
        env = {k: v for k, v in os.environ.items() if not k.startswith("TEAMAI_")}
        env["CLAUDE_PROJECT_DIR"] = str(self.root)
        hook = subprocess.Popen(
            ["bash", str(SEND), "PostToolUse"], cwd=self.root, env=env,
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            start_new_session=True,
        )
        hook.stdin.write(json.dumps({"session_id": session, "tool_name": "Bash"}).encode())
        hook.stdin.close()
        hook.stdin = None
        return hook

    def finish(self, hook):
        self.assertEqual(hook.communicate(timeout=10), (b"", b""))
        self.assertEqual(hook.returncode, 0)

    def send(self, session):
        self.finish(self.start_hook(session))

    def pending(self):
        if not self.outbox.exists():
            return []
        return [json.loads(line) for line in self.outbox.read_text().splitlines()]

    def test_append_during_batch_survives_trim(self):
        self.response = lambda path, events: (503, {})
        self.send("old")
        old_id = self.pending()[0]["eventId"]
        entered, release = threading.Event(), threading.Event()

        def respond(path, events):
            if path.endswith("/batch"):
                entered.set()
                release.wait(2.5)
                return 202, {"accepted": 0, "duplicates": 1, "rejected": 0}
            return (503 if events[0]["sessionId"] == "parallel" else 202), {}

        self.response = respond
        owner = self.start_hook("owner")
        try:
            self.assertTrue(entered.wait(2))
            self.send("parallel")
        finally:
            release.set()
            self.finish(owner)
        pending = self.pending()
        self.assertEqual([event["sessionId"] for event in pending], ["parallel"])
        parallel_id = pending[0]["eventId"]
        self.response = lambda path, events: (202, {})
        self.send("next")
        self.assertEqual(self.pending(), [])
        self.assertEqual(
            [events[0]["eventId"] for path, events in self.requests if path.endswith("/batch")],
            [old_id, parallel_id],
        )

    def test_rejects_only_poison_and_keeps_transient_events(self):
        self.response = lambda path, events: (429, {})
        for session in ("old-good", "poison", "retry"):
            self.send(session)
        ids = {event["sessionId"]: event["eventId"] for event in self.pending()}

        def respond(path, events):
            sessions = {event["sessionId"] for event in events}
            if "poison" in sessions:
                if path.endswith("/batch"):
                    return 202, {"accepted": len(events) - 1, "duplicates": 0, "rejected": 1}
                return 400, {"message": "private response"}
            if "retry" in sessions:
                return 503, {}
            return 202, {}

        self.response = respond
        self.send("current")
        self.assertEqual([event["sessionId"] for event in self.pending()], ["retry", "current"])
        self.assertEqual(self.pending()[0]["eventId"], ids["retry"])
        rejected = json.loads(self.rejected.read_text())
        self.assertEqual(rejected["eventId"], ids["poison"])
        self.assertEqual(self.rejected.stat().st_mode & 0o777, 0o600)
        self.response = lambda path, events: (202, {"accepted": 0, "duplicates": len(events)})
        self.send("next")
        self.assertEqual(self.pending(), [])
        self.assertEqual(json.loads(self.rejected.read_text())["eventId"], ids["poison"])

    def test_restart_replays_in_flight_event_with_same_id(self):
        entered, release = threading.Event(), threading.Event()

        def respond(path, events):
            entered.set()
            release.wait(3)
            return 202, {}

        self.response = respond
        hook = self.start_hook("interrupted")
        try:
            self.assertTrue(entered.wait(2))
            original_id = self.requests[0][1][0]["eventId"]
        finally:
            os.killpg(hook.pid, signal.SIGKILL)
            hook.communicate(timeout=5)
            release.set()

        self.assertEqual(self.pending()[0]["eventId"], original_id)
        self.response = lambda path, events: (202, {"accepted": 0, "duplicates": 1})
        self.send("restart")
        self.assertEqual(self.requests[1][0], "/v1/events/batch")
        self.assertEqual(self.requests[1][1][0]["eventId"], original_id)
        self.assertEqual(self.pending(), [])

    def test_http_batch_rejection_and_malformed_legacy_line(self):
        self.outbox.write_bytes(b"legacy incomplete line\n")
        self.response = lambda path, events: (503, {})
        self.send("old")
        old_id = self.pending()[0]["eventId"]

        def respond(path, events):
            if path.endswith("/batch"):
                return 413, {}
            return (400 if events[0]["sessionId"] == "old" else 202), {}

        self.response = respond
        self.send("valid")
        self.assertEqual(self.pending(), [])
        broken, rejected = self.rejected.read_bytes().splitlines()
        self.assertEqual(broken, b"legacy incomplete line")
        self.assertEqual(json.loads(rejected)["eventId"], old_id)
        self.assertEqual(self.requests[-1][1][0]["sessionId"], "valid")

    def test_legacy_batch_limit_trims_only_delivered_rows(self):
        legacy = [{"sessionId": "legacy", "eventId": f"legacy-{i}"} for i in range(501)]
        rows = [json.dumps(event) for event in legacy]
        rows.insert(1, "")
        self.outbox.write_text("\n".join(rows))

        self.send("first")
        self.assertEqual(self.requests[0], ("/v1/events/batch", legacy[:500]))
        self.assertEqual(self.pending(), legacy[500:])
        self.send("second")
        self.assertEqual(self.requests[2], ("/v1/events/batch", legacy[500:]))
        self.assertEqual(self.pending(), [])


if __name__ == "__main__":
    unittest.main()
