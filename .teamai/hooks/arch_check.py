#!/usr/bin/env python3
"""공용 규칙(.teamai/standards.md)의 아키텍처 칸으로 아키텍처 검사 테스트와 워크플로를 만든다.

사용: python3 .teamai/hooks/arch_check.py [--root <저장소>] [--standards <파일>]
- build.gradle은 고치지 않고 필요한 의존성 조각만 출력한다.
- 이미 있는 파일은 덮어쓰지 않고 알린다.
"""
import argparse
import os
import re
import sys

TYPES = ("layered", "modules")
DEFAULTS = {
    "javaVersion": "25",
    "archunitVersion": "1.5.1",
    "springModulithVersion": "2.2.0",
}
BLOCK_RE = re.compile(r"```teamai-architecture\s*\n(.*?)```", re.S)
PACKAGE_RE = re.compile(r"^[a-z_][a-z0-9_]*(\.[a-z_][a-z0-9_]*)*$")


class ArchConfigError(Exception):
    pass


def read_config(text):
    """standards.md 본문에서 ```teamai-architecture 칸을 읽는다(읽는 쪽 코드는 여기 한 곳)."""
    match = BLOCK_RE.search(text)
    if not match:
        raise ArchConfigError(
            "공용 규칙에 아키텍처 칸이 없어요. .teamai/standards.md에 아래처럼 적어 주세요:\n"
            "```teamai-architecture\ntype: layered        # layered(계층형) 또는 modules(기능별 모듈)\n"
            "basePackage: com.example.app\n```"
        )
    config = dict(DEFAULTS)
    for line in match.group(1).splitlines():
        line = line.split("#", 1)[0].strip()
        if not line:
            continue
        if ":" not in line:
            raise ArchConfigError(f"아키텍처 칸의 줄을 읽을 수 없어요: {line}")
        key, value = (part.strip() for part in line.split(":", 1))
        config[key] = value
    if config.get("type") not in TYPES:
        raise ArchConfigError(f"type은 {' 또는 '.join(TYPES)} 중 하나여야 해요: {config.get('type')}")
    if not PACKAGE_RE.match(config.get("basePackage", "")):
        raise ArchConfigError(f"basePackage가 올바른 자바 패키지가 아니에요: {config.get('basePackage')}")
    return config


LAYERED_TEST = """package {base}.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** team-ai가 공용 규칙(계층형)으로 만든 검사예요. controller → service → repository 방향만 허용해요. */
class LayeredArchitectureTest {{

	private static final JavaClasses CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
		.importPackages("{base}");

	@Test
	void layersOnlyDependDownward() {{
		layeredArchitecture().consideringOnlyDependenciesInLayers()
			.withOptionalLayers(true)
			.layer("Controller").definedBy("{base}..controller..")
			.layer("Service").definedBy("{base}..service..")
			.layer("Repository").definedBy("{base}..repository..")
			.whereLayer("Controller").mayNotBeAccessedByAnyLayer()
			.whereLayer("Service").mayOnlyBeAccessedByLayers("Controller")
			.whereLayer("Repository").mayOnlyBeAccessedByLayers("Service")
			.check(CLASSES);
	}}

	@Test
	void packagesAreFreeOfCycles() {{
		slices().matching("{base}.(**)").should().beFreeOfCycles().allowEmptyShould(true).check(CLASSES);
	}}

}}
"""

MODULES_TEST = """package {base}.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** team-ai가 공용 규칙(기능별 모듈)으로 만든 검사예요. 모듈 경계와 모듈 간 순환을 막아요. */
class ModuleArchitectureTest {{

	private static final JavaClasses CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
		.importPackages("{base}");

	@Test
	void verifiesSpringModulithBoundaries() {{
		ApplicationModules.of("{base}").verify();
	}}

	@Test
	void modulesAreFreeOfCycles() {{
		slices().matching("{base}.(*)..").should().beFreeOfCycles().allowEmptyShould(true).check(CLASSES);
	}}

}}
"""

WORKFLOW = """# team-ai가 공용 규칙의 아키텍처 칸으로 만든 워크플로예요. 아키텍처 검사 테스트만 돌려요.
name: teamai-arch-check

on:
  push:
  pull_request:

jobs:
  arch-check:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '{javaVersion}'
      - uses: gradle/actions/setup-gradle@v4
      - name: 아키텍처 검사
        run: ./gradlew test --tests '{base}.architecture.*'
"""

DEPENDENCIES = {
    "layered": """dependencies {{
	testImplementation 'com.tngtech.archunit:archunit-junit5:{archunitVersion}'
}}""",
    "modules": """dependencies {{
	testImplementation 'com.tngtech.archunit:archunit-junit5:{archunitVersion}'
	testImplementation 'org.springframework.modulith:spring-modulith-starter-test'
}}
dependencyManagement {{
	imports {{
		mavenBom 'org.springframework.modulith:spring-modulith-bom:{springModulithVersion}'
	}}
}}""",
}


def plan_files(config):
    """만들 파일 경로(저장소 기준)와 내용을 돌려준다."""
    base = config["basePackage"]
    values = dict(config, base=base)
    if config["type"] == "layered":
        name, template = "LayeredArchitectureTest.java", LAYERED_TEST
    else:
        name, template = "ModuleArchitectureTest.java", MODULES_TEST
    test_path = os.path.join("src", "test", "java", *base.split("."), "architecture", name)
    return {
        test_path: template.format(**values),
        os.path.join(".github", "workflows", "teamai-arch-check.yml"): WORKFLOW.format(**values),
    }


def dependency_snippet(config):
    return DEPENDENCIES[config["type"]].format(**config)


def generate(root, standards_path, out=sys.stdout):
    """파일을 만들고 (만든 파일, 건너뛴 파일)을 돌려준다."""
    with open(standards_path, encoding="utf-8") as f:
        config = read_config(f.read())
    created, skipped = [], []
    for rel, content in plan_files(config).items():
        path = os.path.join(root, rel)
        if os.path.exists(path):
            skipped.append(rel)
            print(f"이미 있어서 덮어쓰지 않았어요: {rel}", file=out)
            continue
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(content)
        created.append(rel)
        print(f"만들었어요: {rel}", file=out)
    print("\nbuild.gradle은 고치지 않았어요. 아래 의존성이 없으면 직접 넣어 주세요:\n", file=out)
    print(dependency_snippet(config), file=out)
    return created, skipped


def main(argv=None):
    parser = argparse.ArgumentParser(description="공용 규칙의 아키텍처 칸으로 아키텍처 검사를 만들어요.")
    parser.add_argument("--root", default=".", help="검사를 만들 저장소(기본: 현재 폴더)")
    parser.add_argument("--standards", help="공용 규칙 파일(기본: <root>/.teamai/standards.md)")
    args = parser.parse_args(argv)
    standards = args.standards or os.path.join(args.root, ".teamai", "standards.md")
    if not os.path.exists(standards):
        print(f"공용 규칙 파일이 없어요: {standards}", file=sys.stderr)
        return 1
    try:
        generate(args.root, standards)
    except ArchConfigError as e:
        print(str(e), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
