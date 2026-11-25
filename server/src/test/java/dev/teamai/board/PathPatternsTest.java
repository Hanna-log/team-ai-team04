package dev.teamai.board;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class PathPatternsTest {

	@Test
	void doubleStarMatchesAnyDepthUnderFolder() {
		assertThat(PathPatterns.matches("auth/**", "auth/Login.java")).isTrue();
		assertThat(PathPatterns.matches("auth/**", "auth/token/Jwt.java")).isTrue();
		assertThat(PathPatterns.matches("auth/**", "authz/Policy.java")).isFalse();
		assertThat(PathPatterns.matches("auth/**", "web/auth/Login.tsx")).isFalse();
	}

	@Test
	void leadingDoubleStarMatchesAnyFolderIncludingRoot() {
		assertThat(PathPatterns.matches("**/*.sql", "V1__init.sql")).isTrue();
		assertThat(PathPatterns.matches("**/*.sql", "server/db/V1__init.sql")).isTrue();
		assertThat(PathPatterns.matches("**/*.sql", "server/db/V1__init.sqlx")).isFalse();
	}

	@Test
	void singleStarAndQuestionMarkStayInsideOneFolder() {
		assertThat(PathPatterns.matches("web/src/*.tsx", "web/src/App.tsx")).isTrue();
		assertThat(PathPatterns.matches("web/src/*.tsx", "web/src/components/Card.tsx")).isFalse();
		assertThat(PathPatterns.matches("docs/0?-*.md", "docs/07-overlap.md")).isTrue();
		assertThat(PathPatterns.matches("docs/0?-*.md", "docs/107-overlap.md")).isFalse();
	}

	@Test
	void plainPatternMatchesSameFileOrFolderBelow() {
		assertThat(PathPatterns.matches("README.md", "README.md")).isTrue();
		assertThat(PathPatterns.matches("server/src", "server/src/Main.java")).isTrue();
		assertThat(PathPatterns.matches("server/src", "server/srcx/Main.java")).isFalse();
		assertThat(PathPatterns.matches("web/", "web/package.json")).isTrue();
	}

	@Test
	void normalizesLeadingDotSlashAndBackslashAndIgnoresBlank() {
		assertThat(PathPatterns.matches("./auth/**", "/auth/a.java")).isTrue();
		assertThat(PathPatterns.matches("auth\\**", "auth\\a.java")).isTrue();
		assertThat(PathPatterns.matches("a+b(c)/*.txt", "a+b(c)/x.txt")).isTrue();
		assertThat(PathPatterns.matches("", "auth/a.java")).isFalse();
		assertThat(PathPatterns.matches("auth/**", " ")).isFalse();
	}

	/** 훅(.teamai/hooks/lib.py)의 작업 전 검사도 같은 예시 파일로 시험한다. 두 결과가 같아야 한다. */
	@Test
	void sharedExamplesWithHookGiveSameResults() throws Exception {
		Path cases = Files.exists(Path.of(".teamai/hooks/tests/path-pattern-cases.json"))
				? Path.of(".teamai/hooks/tests/path-pattern-cases.json")
				: Path.of("../.teamai/hooks/tests/path-pattern-cases.json");
		JsonNode all = JsonMapper.shared().readTree(Files.readString(cases));
		assertThat(all.size()).isGreaterThan(10);
		for (JsonNode c : all) {
			assertThat(PathPatterns.matches(c.get(0).asString(), c.get(1).asString()))
				.as("%s ~ %s", c.get(0).asString(), c.get(1).asString())
				.isEqualTo(c.get(2).asBoolean());
		}
	}

}
