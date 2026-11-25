package dev.teamai.digest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.teamai.board.BoardDigest;
import dev.teamai.board.CardStatus;
import dev.teamai.session.SessionViews;
import dev.teamai.session.StructuredSummary;

import static org.assertj.core.api.Assertions.assertThat;

class DigestComposerTest {

	static final LocalDate DAY = LocalDate.of(2026, 11, 25);

	static SessionViews.Item session(String member, String summary, StructuredSummary st) {
		Instant t = Instant.parse("2026-11-24T10:00:00Z");
		return new SessionViews.Item(UUID.randomUUID(), "s", UUID.randomUUID(), member, "claude-code", t, null, false, t,
				1, 1, 0, 0, null, summary, t, List.of(), st, null, 0);
	}

	@Test
	void groupsByMemberAndMixesLegacySummaries() {
		var st = new StructuredSummary("401 응답 추가", "done", List.of("401 처리"), List.of(), List.of("응답 모양 바뀜"),
				List.of("재발급 경로"));
		List<String> parts = DigestComposer.compose("알파", DAY,
				List.of(session("지민", null, st), session("민수", "옛 요약 첫 줄\n둘째 줄", null),
						session("지민", "지민 옛 요약", null)),
				List.of(new BoardDigest.CardMove(12, "로그인", CardStatus.IN_PROGRESS, CardStatus.IN_REVIEW, Instant.now())),
				List.of(new BoardDigest.OverlapNote("민수", "지민", 12, "로그인", List.of("a.java", "b.java"), false,
						Instant.now())));
		assertThat(parts).hasSize(1);
		String m = parts.getFirst();
		assertThat(m).contains("알파 매일 진행 요약 · 2026-11-25", "__지민__\n- 401 응답 추가 · 완료\n  남은 일: 재발급 경로\n- 지민 옛 요약",
				"__민수__\n- 옛 요약 첫 줄", "- #12 로그인: 진행 중 → 리뷰 중", "겹침: 민수 ↔ 지민 #12 로그인 (a.java, b.java)",
				"📢 지민: 응답 모양 바뀜");
		assertThat(m).doesNotContain("둘째 줄", "401 처리");
	}

	@Test
	void emptyDayProducesNothing() {
		assertThat(DigestComposer.compose("알파", DAY, List.of(), List.of(), List.of())).isEmpty();
	}

	@Test
	void splitsOverDiscordLimit() {
		List<SessionViews.Item> many = new ArrayList<>();
		for (int i = 0; i < 80; i++) {
			many.add(session("팀원" + i, "작업 " + i + " ".repeat(0) + "가".repeat(40), null));
		}
		List<String> parts = DigestComposer.compose("알파", DAY, many, List.of(), List.of());
		assertThat(parts.size()).isGreaterThan(1);
		assertThat(parts).allSatisfy(p -> assertThat(p.length()).isLessThanOrEqualTo(2000));
		assertThat(String.join("\n", parts)).contains("__팀원0__", "__팀원79__");
		assertThat(DigestComposer.split(List.of("x".repeat(4500)), 2000)).extracting(String::length)
			.containsExactly(2000, 2000, 500);
	}

}
