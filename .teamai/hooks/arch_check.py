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
    "jpa": "false",
    "queryLimit": "3",
}
NPLUSONE_PREFIX = "N+1 의심"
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
    if config["jpa"].lower() not in ("true", "false"):
        raise ArchConfigError(f"jpa는 true 또는 false여야 해요: {config['jpa']}")
    config["jpa"] = config["jpa"].lower()
    if not config["queryLimit"].isdigit() or int(config["queryLimit"]) < 1:
        raise ArchConfigError(f"queryLimit은 1 이상의 정수여야 해요: {config['queryLimit']}")
    return config


def uses_jpa(config):
    return config.get("jpa") == "true"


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

QUERY_COUNTER = """package {base}.architecture;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/** team-ai가 만든 쿼리 수 도우미예요. Hibernate Statistics로 실행된 SQL 수를 세요(새 라이브러리 없음). */
public final class QueryCounter {{

	private final Statistics statistics;

	public QueryCounter(EntityManagerFactory entityManagerFactory) {{
		this.statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		this.statistics.setStatisticsEnabled(true);
	}}

	/** action을 돌리는 동안 실행된 SQL 수. */
	public long count(Runnable action) {{
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}}

	/** 쿼리 수가 상한을 넘으면 "N+1 의심: 쿼리 21번(상한 3번) — 대상"으로 실패해요. */
	public void assertAtMost(int limit, String what, Runnable action) {{
		long queries = count(action);
		if (queries > limit) {{
			throw new AssertionError("N+1 의심: 쿼리 " + queries + "번(상한 " + limit + "번) — " + what);
		}}
	}}

}}
"""

QUERY_COUNT_TEST = """package {base}.architecture;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.Attribute;
import java.lang.reflect.Field;
import java.util.List;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * team-ai가 공용 규칙(jpa: true)으로 만든 쿼리 수 검사예요.
 * 리포지토리마다 findAll()로 읽고 읽은 행의 연관(지연 로딩 포함)을 한 단계 열어 볼 때
 * 실행된 SQL이 상한({queryLimit}번) 이하인지 확인해요. 데이터가 있어야 N+1이 드러나요.
 * 대표 API 호출을 따로 재고 싶으면 QueryCounter.assertAtMost로 테스트를 더 만드세요.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class QueryCountTest {{

	static final int QUERY_LIMIT = {queryLimit};

	@Autowired
	EntityManagerFactory entityManagerFactory;

	@Autowired
	PlatformTransactionManager transactionManager;

	@Autowired(required = false)
	List<JpaRepository<?, ?>> repositories = List.of();

	@Test
	void repositoryReadsStayUnderQueryLimit() {{
		QueryCounter counter = new QueryCounter(entityManagerFactory);
		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		for (JpaRepository<?, ?> repository : repositories) {{
			String what = name(repository) + ".findAll()";
			tx.executeWithoutResult(status -> counter.assertAtMost(QUERY_LIMIT, what, () -> openAssociations(repository.findAll())));
		}}
	}}

	private void openAssociations(List<?> rows) {{
		for (Object row : rows) {{
			for (Attribute<?, ?> attribute : entityManagerFactory.getMetamodel().entity(Hibernate.getClass(row)).getAttributes()) {{
				if (attribute.isAssociation() && attribute.getJavaMember() instanceof Field field) {{
					try {{
						field.setAccessible(true);
						Hibernate.initialize(field.get(row));
					}}
					catch (IllegalAccessException e) {{
						throw new IllegalStateException(e);
					}}
				}}
			}}
		}}
	}}

	private static String name(Object repository) {{
		Class<?>[] interfaces = repository.getClass().getInterfaces();
		return interfaces.length > 0 ? interfaces[0].getSimpleName() : repository.getClass().getSimpleName();
	}}

}}
"""

WORKFLOW = """# team-ai가 공용 규칙의 아키텍처 칸으로 만든 워크플로예요. 아키텍처 검사 테스트만 돌려요.
name: teamai-arch-check

on:
  push:
  pull_request:

permissions:
  contents: read

jobs:
  arch-check:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.4.0
        with:
          persist-credentials: false
      - uses: actions/setup-java@cf277c60eb25467037889841efdb72551f06f6c3 # v4.9.1
        with:
          distribution: temurin
          java-version: '{javaVersion}'
      - uses: gradle/actions/setup-gradle@748248ddd2a24f49513d8f472f81c3a07d4d50e1 # v4.4.4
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
    test_dir = os.path.join("src", "test", "java", *base.split("."), "architecture")
    files = {os.path.join(test_dir, name): template.format(**values)}
    if uses_jpa(config):
        files[os.path.join(test_dir, "QueryCounter.java")] = QUERY_COUNTER.format(**values)
        files[os.path.join(test_dir, "QueryCountTest.java")] = QUERY_COUNT_TEST.format(**values)
    files[os.path.join(".github", "workflows", "teamai-arch-check.yml")] = WORKFLOW.format(**values)
    return files


JPA_DEPENDENCIES = """
// 쿼리 수 검사(jpa: true): JPA·테스트 스타터가 없으면 함께 넣어 주세요.
dependencies {
	testImplementation 'org.springframework.boot:spring-boot-starter-test'
}"""


def dependency_snippet(config):
    snippet = DEPENDENCIES[config["type"]].format(**config)
    return snippet + JPA_DEPENDENCIES if uses_jpa(config) else snippet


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
