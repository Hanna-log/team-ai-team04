"""arch_check.py 생성기 테스트. 실행: python3 -m unittest discover -s .teamai/hooks/tests -p 'test_arch_check.py'"""
import io
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
import arch_check  # noqa: E402


def standards(body):
    return f"# 공용 규칙\n\n```teamai-architecture\n{body}\n```\n"


class ArchCheckTest(unittest.TestCase):

    def run_generate(self, text):
        root = tempfile.mkdtemp()
        path = os.path.join(root, "standards.md")
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)
        out = io.StringIO()
        created, skipped = arch_check.generate(root, path, out)
        return root, created, skipped, out.getvalue()

    def read(self, root, rel):
        with open(os.path.join(root, rel), encoding="utf-8") as f:
            return f.read()

    def test_layered_generates_layer_rules_and_workflow(self):
        root, created, _, out = self.run_generate(standards("type: layered\nbasePackage: com.example.app"))
        test_rel = "src/test/java/com/example/app/architecture/LayeredArchitectureTest.java"
        self.assertEqual(created, [test_rel, ".github/workflows/teamai-arch-check.yml"])
        test = self.read(root, test_rel)
        self.assertIn("package com.example.app.architecture;", test)
        self.assertIn('.whereLayer("Repository").mayOnlyBeAccessedByLayers("Service")', test)
        self.assertIn("beFreeOfCycles()", test)
        workflow = self.read(root, ".github/workflows/teamai-arch-check.yml")
        self.assertIn("pull_request:", workflow)
        self.assertIn("--tests 'com.example.app.architecture.*'", workflow)
        self.assertIn("java-version: '25'", workflow)
        self.assertIn("archunit-junit5:1.5.1", out)
        self.assertNotIn("spring-modulith", out)

    def test_modules_generates_modulith_verify_with_custom_versions(self):
        root, created, _, out = self.run_generate(standards(
            "type: modules\nbasePackage: org.acme.shop\njavaVersion: 21\nspringModulithVersion: 1.4.0"))
        test = self.read(root, "src/test/java/org/acme/shop/architecture/ModuleArchitectureTest.java")
        self.assertIn('ApplicationModules.of("org.acme.shop").verify();', test)
        self.assertIn('slices().matching("org.acme.shop.(*)..")', test)
        self.assertIn("java-version: '21'", self.read(root, ".github/workflows/teamai-arch-check.yml"))
        self.assertIn("spring-modulith-bom:1.4.0", out)

    def test_jpa_off_by_default_makes_no_query_count_files(self):
        _, created, _, out = self.run_generate(standards("type: layered\nbasePackage: com.example.app"))
        self.assertFalse(any("QueryCount" in rel for rel in created))
        self.assertNotIn("쿼리 수 검사", out)

    def test_jpa_on_generates_query_counter_and_test_with_limit(self):
        root, created, _, out = self.run_generate(standards(
            "type: modules\nbasePackage: com.example.app\njpa: true\nqueryLimit: 5"))
        base = "src/test/java/com/example/app/architecture/"
        self.assertIn(base + "QueryCounter.java", created)
        self.assertIn(base + "QueryCountTest.java", created)
        counter = self.read(root, base + "QueryCounter.java")
        self.assertIn("getPrepareStatementCount()", counter)
        self.assertIn('"N+1 의심: 쿼리 " + queries + "번(상한 " + limit + "번) — "', counter)
        test = self.read(root, base + "QueryCountTest.java")
        self.assertIn("package com.example.app.architecture;", test)
        self.assertIn("static final int QUERY_LIMIT = 5;", test)
        self.assertIn("spring-boot-starter-test", out)

    def test_jpa_default_limit_and_bad_values(self):
        root, _, _, _ = self.run_generate(standards("type: layered\nbasePackage: com.example.app\njpa: TRUE"))
        test = self.read(root, "src/test/java/com/example/app/architecture/QueryCountTest.java")
        self.assertIn("static final int QUERY_LIMIT = 3;", test)
        with self.assertRaises(arch_check.ArchConfigError):
            arch_check.read_config(standards("type: layered\nbasePackage: a.b\njpa: maybe"))
        with self.assertRaises(arch_check.ArchConfigError):
            arch_check.read_config(standards("type: layered\nbasePackage: a.b\njpa: true\nqueryLimit: 0"))

    def test_existing_query_count_test_is_not_overwritten(self):
        root = tempfile.mkdtemp()
        mine = os.path.join(root, "src/test/java/com/example/app/architecture/QueryCountTest.java")
        os.makedirs(os.path.dirname(mine))
        with open(mine, "w", encoding="utf-8") as f:
            f.write("mine")
        path = os.path.join(root, "standards.md")
        with open(path, "w", encoding="utf-8") as f:
            f.write(standards("type: layered\nbasePackage: com.example.app\njpa: true"))
        created, skipped = arch_check.generate(root, path, io.StringIO())
        self.assertEqual(skipped, ["src/test/java/com/example/app/architecture/QueryCountTest.java"])
        self.assertIn("src/test/java/com/example/app/architecture/QueryCounter.java", created)
        with open(mine, encoding="utf-8") as f:
            self.assertEqual(f.read(), "mine")

    def test_existing_files_are_not_overwritten(self):
        root = tempfile.mkdtemp()
        workflow = os.path.join(root, ".github", "workflows", "teamai-arch-check.yml")
        os.makedirs(os.path.dirname(workflow))
        with open(workflow, "w", encoding="utf-8") as f:
            f.write("mine")
        path = os.path.join(root, "standards.md")
        with open(path, "w", encoding="utf-8") as f:
            f.write(standards("type: layered\nbasePackage: com.example.app"))
        out = io.StringIO()
        created, skipped = arch_check.generate(root, path, out)
        self.assertEqual(skipped, [".github/workflows/teamai-arch-check.yml"])
        self.assertEqual(len(created), 1)
        self.assertIn("덮어쓰지 않았어요", out.getvalue())
        with open(workflow, encoding="utf-8") as f:
            self.assertEqual(f.read(), "mine")

    def test_missing_architecture_block_explains_format(self):
        with self.assertRaises(arch_check.ArchConfigError) as ctx:
            arch_check.read_config("# 공용 규칙\n아키텍처 칸 없음\n")
        self.assertIn("```teamai-architecture", str(ctx.exception))

    def test_invalid_type_and_package_are_rejected(self):
        with self.assertRaises(arch_check.ArchConfigError):
            arch_check.read_config(standards("type: hexagonal\nbasePackage: com.example"))
        with self.assertRaises(arch_check.ArchConfigError):
            arch_check.read_config(standards("type: layered\nbasePackage: Com-Example"))

    def test_main_reports_missing_block_with_exit_code(self):
        root = tempfile.mkdtemp()
        os.makedirs(os.path.join(root, ".teamai"))
        with open(os.path.join(root, ".teamai", "standards.md"), "w", encoding="utf-8") as f:
            f.write("# 비어 있음\n")
        self.assertEqual(arch_check.main(["--root", root]), 1)
        self.assertFalse(os.path.exists(os.path.join(root, ".github")))

    def test_repo_standards_has_architecture_block(self):
        repo_standards = os.path.join(os.path.dirname(__file__), "..", "..", "standards.md")
        with open(repo_standards, encoding="utf-8") as f:
            config = arch_check.read_config(f.read())
        self.assertEqual(config["type"], "modules")
        self.assertEqual(config["basePackage"], "dev.teamai")


if __name__ == "__main__":
    unittest.main()
