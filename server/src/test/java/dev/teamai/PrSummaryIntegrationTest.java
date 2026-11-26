package dev.teamai;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 카드 번호(팀마다 1부터)와 PR 코멘트용 세션 요약 Markdown. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PrSummaryIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void cardNumbersStartAtOnePerTeam() {
		TeamInfo.Created a = team("번호A");
		TeamInfo.Created b = team("번호B");
		assertThat(card(a, "첫째").number()).isEqualTo(1);
		assertThat(card(a, "둘째").number()).isEqualTo(2);
		assertThat(card(b, "남의 첫째").number()).isEqualTo(1);
		assertThat(card(a, "셋째").number()).isEqualTo(3);
	}

	@Test
	void prSummaryRendersStructuredAndLegacySummariesWithoutPrompts() {
		TeamInfo.Created team = team("PR팀");
		MemberInfo jimin = post("/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "지민", "agent", "claude-code"), MemberInfo.class);
		String key = post("/api/teams/" + team.id() + "/members/" + jimin.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
		card(team, "준비 카드");
		CardView card = post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "로그인 고치기", "assigneeId", jimin.id()), CardView.class);
		assertThat(card.number()).isEqualTo(2);

		Instant t = Instant.now();
		String s1 = "pr1-" + UUID.randomUUID();
		event(key, new IncomingEvent("a-" + s1, "SessionStart", "claude-code", s1, t, null, null, null, null, "startup",
				null, null, null, card.id().toString()));
		event(key, new IncomingEvent("b-" + s1, "UserPromptSubmit", "claude-code", s1, t.plusSeconds(1), null, null,
				null, null, null, null, "비밀 프롬프트 원문", null));
		event(key, new IncomingEvent("c-" + s1, "PostToolUse", "claude-code", s1, t.plusSeconds(2), "Bash", null,
				"./gradlew test", "passed", null, null, null, null));
		post("/v1/sessions/" + s1 + "/summary", key,
				Map.of("structured", Map.of("headline", "401 응답 추가", "status", "done", "done", List.of("401 처리"),
						"decisions", List.of("필터에서 처리: 컨트롤러마다 반복 피함"), "headsUp", List.of("응답 모양 바뀜"),
						"remaining", List.of("재발급 경로"))),
				Map.class);

		String s2 = "pr2-" + UUID.randomUUID();
		event(key, new IncomingEvent("a-" + s2, "SessionStart", "codex", s2, t.plusSeconds(10), null, null, null,
				null, "startup", null, null, null, card.id().toString()));
		post("/v1/sessions/" + s2 + "/summary", key, Map.of("summary", "옛 자유 문장 요약"), Map.class);

		String s3 = "pr3-" + UUID.randomUUID();
		event(key, new IncomingEvent("g-" + s3, "SessionStart", "antigravity", s3, t.plusSeconds(20), null, null, null,
				null, "startup", null, null, null, card.id().toString()));
		post("/v1/sessions/" + s3 + "/summary", key, Map.of("summary", "Antigravity 요약"), Map.class);

		String md = get("/v1/cards/2/pr-summary", team.teamKey());
		assertThat(md).contains("#2 · 로그인 고치기", "담당자: 지민", "401 응답 추가 · 완료", "401 처리",
				"필터에서 처리: 컨트롤러마다 반복 피함", "응답 모양 바뀜", "재발급 경로", "통과 1", "> 옛 자유 문장 요약",
				"지민 · Claude Code ·", "지민 · Codex ·", "지민 · Antigravity ·");
		assertThat(md).doesNotContain("비밀 프롬프트 원문");
		assertThat(get("/api/teams/" + team.id() + "/cards/by-number/2/pr-summary", team.teamKey())).isEqualTo(md);

		TeamInfo.Created other = team("남의팀");
		assertThatThrownBy(() -> get("/api/teams/" + team.id() + "/cards/by-number/2/pr-summary", other.teamKey()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> get("/v1/cards/2/pr-summary", other.teamKey()))
			.isInstanceOf(HttpClientErrorException.NotFound.class);
		assertThatThrownBy(() -> get("/v1/cards/2/pr-summary", key))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
	}

	private TeamInfo.Created team(String name) {
		return post("/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()), TeamInfo.Created.class);
	}

	private CardView card(TeamInfo.Created team, String title) {
		return post("/api/teams/" + team.id() + "/cards", team.teamKey(), Map.of("title", title), CardView.class);
	}

	private void event(String key, IncomingEvent e) {
		post("/v1/events", key, e, Map.class);
	}

	private String get(String path, String key) {
		return http.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(String.class);
	}

	private <T> T post(String path, String key, Object body, Class<T> type) {
		var spec = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.body(body);
		}
		return spec.retrieve().body(type);
	}

}
