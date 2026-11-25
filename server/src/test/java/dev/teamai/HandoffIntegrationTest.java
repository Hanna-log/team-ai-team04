package dev.teamai;

import java.time.Instant;
import java.util.HashMap;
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

/** 카드 이어받기: 담당자 변경 기록과 인수인계 내용(이미 저장된 요약·바뀐 파일·카드 기록만 조합). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HandoffIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void reassigningRecordsActivityAndBuildsHandoffFromPreviousAssigneeSessions() {
		TeamInfo.Created team = post("/api/teams", null, Map.of("name", "이어받기팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		MemberInfo jimin = member(team, "지민");
		MemberInfo seojun = member(team, "서준");
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);

		CardView card = post("/api/teams/" + team.id() + "/cards", jiminKey,
				Map.of("title", "로그인 API 고치기", "description", "만료 토큰 재발급 경로 남음", "assigneeId", jimin.id()),
				CardView.class);
		assertThat(card.handoff()).isNull();

		// 지민이 카드로 세션을 열고 파일을 고치고 요약을 남긴다.
		String sid = "h-" + UUID.randomUUID();
		Instant t = Instant.now();
		event(jiminKey, new IncomingEvent("e1-" + sid, "SessionStart", "claude-code", sid, t, null, null, null, null,
				"startup", null, null, null, card.id().toString()));
		event(jiminKey, new IncomingEvent("e2-" + sid, "PostToolUse", "claude-code", sid, t.plusSeconds(1), "Edit",
				"auth/Login.java", null, null, null, null, null, null));
		post("/v1/sessions/" + sid + "/summary", jiminKey, Map.of("summary", "401 처리 추가, 재발급은 아직"), Map.class);

		// 담당자가 아직 지민이면 이전 담당자 세션이 없으므로 인수인계는 없다.
		assertThat(getCard(card.id(), jiminKey).handoff()).isNull();

		// 지민이 서준에게 넘긴다.
		CardView moved = assign(card.id(), jiminKey, seojun.id());
		assertThat(moved.assignee().name()).isEqualTo("서준");
		assertThat(moved.activities()).anySatisfy(a -> {
			assertThat(a.kind()).isEqualTo("ASSIGNEE_CHANGED");
			assertThat(a.memberName()).isEqualTo("지민");
			assertThat(a.fromMemberName()).isEqualTo("지민");
			assertThat(a.toMemberName()).isEqualTo("서준");
			assertThat(a.occurredAt()).isNotNull();
		});

		CardView.Handoff handoff = getCard(card.id(), seojunKey).handoff();
		assertThat(handoff).isNotNull();
		assertThat(handoff.remaining()).isEqualTo("만료 토큰 재발급 경로 남음");
		assertThat(handoff.sessions()).singleElement().satisfies(s -> {
			assertThat(s.memberName()).isEqualTo("지민");
			assertThat(s.summary()).isEqualTo("401 처리 추가, 재발급은 아직");
			assertThat(s.changedFiles()).containsExactly("auth/Login.java");
		});
		assertThat(handoff.changedFiles()).containsExactly("auth/Login.java");
		assertThat(handoff.activities()).anySatisfy(a -> assertThat(a.kind()).isEqualTo("ASSIGNEE_CHANGED"));

		// 같은 담당자로 다시 지정하면 기록이 늘지 않는다.
		int before = getCard(card.id(), seojunKey).activities().size();
		assertThat(assign(card.id(), team.teamKey(), seojun.id()).activities()).hasSize(before);
	}

	@Test
	void otherTeamCannotReassignOrReadHandoffAndForeignAssigneeIsRejected() {
		TeamInfo.Created team = post("/api/teams", null, Map.of("name", "우리-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		TeamInfo.Created other = post("/api/teams", null, Map.of("name", "남-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		MemberInfo jimin = member(team, "지민");
		MemberInfo outsider = member(other, "외부");
		String outsiderKey = issueKey(other, outsider);
		CardView card = post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "카드", "assigneeId", jimin.id()), CardView.class);

		assertThatThrownBy(() -> assign(card.id(), outsiderKey, outsider.id()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> getCard(card.id(), outsiderKey)).isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> assign(card.id(), team.teamKey(), outsider.id()))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);

		// 팀 키로 바꾸면 바꾼 사람은 비어 있고, 이전 세션이 없으니 인수인계도 없다.
		CardView cleared = assign(card.id(), team.teamKey(), null);
		assertThat(cleared.assignee()).isNull();
		assertThat(cleared.handoff()).isNull();
		assertThat(cleared.activities()).singleElement().satisfies(a -> {
			assertThat(a.memberName()).isNull();
			assertThat(a.fromMemberName()).isEqualTo("지민");
			assertThat(a.toMemberName()).isNull();
		});
	}

	private MemberInfo member(TeamInfo.Created team, String name) {
		return post("/api/teams/" + team.id() + "/members", team.teamKey(), Map.of("name", name, "agent", "claude-code"),
				MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return post("/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private void event(String key, IncomingEvent e) {
		post("/v1/events", key, e, Map.class);
	}

	private CardView assign(UUID cardId, String key, UUID assigneeId) {
		Map<String, Object> body = new HashMap<>();
		body.put("assigneeId", assigneeId);
		return http.patch()
			.uri("/api/cards/{id}/assignee", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.retrieve()
			.body(CardView.class);
	}

	private CardView getCard(UUID cardId, String key) {
		return http.get()
			.uri("/api/cards/{id}", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(CardView.class);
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
