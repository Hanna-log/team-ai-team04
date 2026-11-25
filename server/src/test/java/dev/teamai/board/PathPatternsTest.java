package dev.teamai.board;

import org.junit.jupiter.api.Test;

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

}
