package dev.teamai;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 세션 끝 아키텍처 검사 결과: 세션에 저장되고, 연결된 카드에 마지막 결과 배지 데이터로 보인다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArchCheckIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void latestArchCheckOfLinkedSessionShowsOnCardAndOtherTeamDoesNotSeeIt() {
		TeamInfo.Created team = createTeam("검사팀");
		MemberInfo jimin = addMember(team, "지민");
		String key = issueKey(team, jimin);
		CardView card = createCard(team, "주문 모듈 정리", jimin.id());
		CardView untouched = createCard(team, "검사 없는 카드", jimin.id());

		String session = "a-" + UUID.randomUUID();
		Instant start = Instant.now().minusSeconds(60);
		event(key, Map.of("event", "SessionStart", "sessionId", session, "cardId", card.id().toString(),
				"occurredAt", start.toString()));
		event(key, archCheck(session, "failed", "order → payment.internal 참조 (OrderService.java)", 4200,
				start.plusSeconds(10)));
		event(key, archCheck(session, "passed", null, 3100, start.plusSeconds(30)));
		// 아웃박스로 늦게 도착한 옛 결과는 마지막 결과를 덮어쓰지 않는다.
		event(key, archCheck(session, "timeout", "시간 초과", 180000, start.plusSeconds(20)));

		List<CardView> board = list(team.id(), team.teamKey());
		CardView found = board.stream().filter(c -> c.id().equals(card.id())).findFirst().orElseThrow();
		assertThat(found.archCheck()).isNotNull();
		assertThat(found.archCheck().result()).isEqualTo("passed");
		assertThat(found.archCheck().durationMs()).isEqualTo(3100);
		assertThat(found.sessions()).singleElement()
			.satisfies(s -> assertThat(s.archCheck().result()).isEqualTo("passed"));
		assertThat(board.stream().filter(c -> c.id().equals(untouched.id())).findFirst().orElseThrow().archCheck())
			.isNull();

		TeamInfo.Created other = createTeam("남의팀");
		MemberInfo outsider = addMember(other, "외부인");
		createCard(other, "남의 카드", outsider.id());
		assertThat(list(other.id(), other.teamKey())).allSatisfy(c -> assertThat(c.archCheck()).isNull());
	}

	@Test
	void failedSummaryIsMaskedAndOldHookEventsStillAccepted() {
		TeamInfo.Created team = createTeam("가림팀");
		MemberInfo seojun = addMember(team, "서준");
		String key = issueKey(team, seojun);
		CardView card = createCard(team, "결제", seojun.id());
		String session = "b-" + UUID.randomUUID();

		// 옛 훅은 archCheck 없이 보낸다.
		assertThat(event(key, Map.of("event", "SessionStart", "sessionId", session, "cardId", card.id().toString())))
			.containsEntry("accepted", 1);
		assertThat(event(key, Map.of("event", "Stop", "sessionId", session, "changedFiles", List.of("A.java"))))
			.containsEntry("accepted", 1);
		assertThat(list(team.id(), team.teamKey()).getFirst().archCheck()).isNull();

		event(key, archCheck(session, "failed", "token=abcdefgh12345678 PaymentController.java", 900, Instant.now()));
		CardView found = list(team.id(), team.teamKey()).getFirst();
		assertThat(found.archCheck().result()).isEqualTo("failed");
		assertThat(found.archCheck().summary()).contains("[REDACTED]").doesNotContain("abcdefgh12345678");

		// 모르는 결과 값은 거절한다.
		assertThatThrownBy(() -> event(key, archCheck(session, "maybe", null, 1, Instant.now())))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);
		assertThat(list(team.id(), team.teamKey()).getFirst().archCheck().result()).isEqualTo("failed");
		assertThat(list(team.id(), team.teamKey()).getFirst().archCheck().kind()).isNull();
	}

	@Test
	@SuppressWarnings("unchecked")
	void queryCountFailureShowsNPlusOneKindOnCard() {
		TeamInfo.Created team = createTeam("쿼리팀");
		MemberInfo seojun = addMember(team, "서준");
		String key = issueKey(team, seojun);
		CardView card = createCard(team, "주문 목록", seojun.id());
		String session = "q-" + UUID.randomUUID();
		event(key, Map.of("event", "SessionStart", "sessionId", session, "cardId", card.id().toString()));

		Map<String, Object> body = new HashMap<>(archCheck(session, "failed", "N+1 의심: 쿼리 21번(상한 3번)", 800,
				Instant.now()));
		Map<String, Object> check = new HashMap<>((Map<String, Object>) body.get("archCheck"));
		check.put("kind", "n-plus-one");
		body.put("archCheck", check);
		event(key, body);

		CardView found = list(team.id(), team.teamKey()).getFirst();
		assertThat(found.archCheck().kind()).isEqualTo("n-plus-one");
		assertThat(found.archCheck().summary()).contains("N+1 의심");

		// 모르는 종류는 거절한다.
		check.put("kind", "slow");
		assertThatThrownBy(() -> event(key, body)).isInstanceOf(HttpClientErrorException.BadRequest.class);
	}

	private static Map<String, Object> archCheck(String session, String result, String summary, long ms,
			Instant at) {
		Map<String, Object> check = new HashMap<>();
		check.put("result", result);
		check.put("summary", summary);
		check.put("durationMs", ms);
		return Map.of("event", "ArchCheck", "sessionId", session, "occurredAt", at.toString(), "archCheck", check);
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> event(String key, Map<String, Object> fields) {
		Map<String, Object> body = new HashMap<>(fields);
		body.put("eventId", "e-" + UUID.randomUUID());
		body.put("agent", "claude-code");
		return post("/v1/events", key, body, Map.class);
	}

	private TeamInfo.Created createTeam(String name) {
		return post("/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()), TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team, String name) {
		return post("/api/teams/" + team.id() + "/members", team.teamKey(), Map.of("name", name, "agent", "claude-code"),
				MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return post("/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private CardView createCard(TeamInfo.Created team, String title, UUID assigneeId) {
		return post("/api/teams/" + team.id() + "/cards", team.teamKey(), Map.of("title", title, "assigneeId", assigneeId),
				CardView.class);
	}

	private List<CardView> list(UUID teamId, String key) {
		return http.get()
			.uri("/api/teams/{id}/cards", teamId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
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
