import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
FIELDS = "1. 요청을 보낸다\n2. 응답을 확인한다\n\n200 응답\n\n500 응답\n\n로컬 PostgreSQL 17\n\n\n\n"


class BugReproTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="team-ai bug repro ")
        self.addCleanup(temporary.cleanup)
        self.repo = Path(temporary.name) / "격리 저장소"
        template = self.repo / "templates/bug-repro"
        template.mkdir(parents=True)
        self.cli = template / "bug-repro"
        if (ROOT / "templates/bug-repro/bug-repro").exists():
            shutil.copy2(ROOT / "templates/bug-repro/bug-repro", self.cli)
        hooks = self.repo / ".teamai/hooks"
        hooks.mkdir(parents=True)
        shutil.copy2(ROOT / ".teamai/hooks/lib.py", hooks)
        self.env = {key: value for key, value in os.environ.items() if not key.startswith("GIT_")}
        self.git("init", "--quiet")
        self.git("-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                 "-c", "core.hooksPath=/dev/null", "commit", "--allow-empty", "-qm", "fixture")

    def git(self, *args):
        return subprocess.check_output(
            ["git", "-C", str(self.repo), *args], env=self.env, encoding="utf-8"
        ).strip()

    def run_cli(self, value, **extra_env):
        return subprocess.run(
            [str(self.cli)], input=value, encoding="utf-8", capture_output=True,
            cwd=self.repo.parent, env={**self.env, **extra_env},
        )

    def test_markdown_uses_checkout_commit_and_preserves_korean(self):
        result = self.run_cli(FIELDS, GIT_DIR=str(self.repo.parent / "missing"))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(self.git("rev-parse", "HEAD"), result.stdout)
        self.assertIn("    1. 요청을 보낸다\n    2. 응답을 확인한다", result.stdout)
        self.assertIn("    로컬 PostgreSQL 17", result.stdout)
        self.assertNotIn("요청 ID", result.stdout)
        self.assertNotIn("테스트 데이터 세트", result.stdout)

    def test_rejects_invalid_input_without_partial_markdown(self):
        for value, message in (
            ("\n", "필수 항목입니다 (재현 단계)."),
            ("입력 도중\n", "표준 입력이 닫혔습니다"),
            ("가" * 2001 + "\n", "최대 2000자"),
            (FIELDS.replace("로컬", "\x1b로컬"), "출력할 수 없는 문자"),
            (FIELDS[:-2] + "bad dataset\n\n", "문자, 숫자"),
            (" " * 2001 + "비밀\n", "최대 2000자"),
        ):
            with self.subTest(message=message):
                result = self.run_cli(value)
                self.assertEqual(result.returncode, 2)
                self.assertEqual(result.stdout, "")
                self.assertIn(message, result.stderr.splitlines()[-1])
                self.assertNotIn("비밀", result.stderr)

    def test_masks_credentials_and_keeps_optional_identifiers(self):
        sentinels = (
            "fixture-password-sentinel",
            "fixture-bearer-sentinel",
            "fixture-private-key-body",
            "tai_i_" + "a" * 32,
            "ghp_" + "a" * 25,
        )
        password, bearer, pem, integration_key, github_token = sentinels
        value = (
            f"password={password}\nAuthorization: Bearer {bearer}\n\n"
            f"-----BEGIN PRIVATE KEY-----\n{pem}\n-----END PRIVATE KEY-----\n\n"
            f"{github_token}\n\n로컬\n\n{integration_key}\n요청-42\n"
        )
        result = self.run_cli(value)
        self.assertEqual(result.returncode, 0, result.stderr)
        for sentinel in sentinels:
            self.assertNotIn(sentinel, result.stdout + result.stderr)
        self.assertIn("password=[REDACTED]", result.stdout)
        self.assertIn("Bearer [REDACTED]", result.stdout)
        self.assertIn("## 테스트 데이터 세트 이름\n\n    [REDACTED]", result.stdout)
        self.assertIn("## 요청 ID\n\n    요청-42", result.stdout)

    def test_rejects_checkout_without_commit(self):
        sha = self.git("rev-parse", "HEAD")
        self.git("update-ref", "-d", "HEAD", sha)
        result = self.run_cli(FIELDS)
        self.assertEqual(result.returncode, 2)
        self.assertEqual(result.stdout, "")
        self.assertIn("현재 Git 커밋을 읽을 수 없습니다", result.stderr)

    def test_accepts_versioned_fixture_reference(self):
        for fixture in ("baseline@v1", "comments-100:v1"):
            with self.subTest(fixture=fixture):
                result = self.run_cli(FIELDS[:-2] + f"{fixture}\n요청-42\n")
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertIn(f"## 테스트 데이터 세트 이름\n\n    {fixture}", result.stdout)

        result = self.run_cli(FIELDS[:-2] + "baseline@v1\n요청@42\n")
        self.assertEqual(result.returncode, 2)
        self.assertEqual(result.stdout, "")
        self.assertIn("요청 ID", result.stderr.splitlines()[-1])


if __name__ == "__main__":
    unittest.main()
