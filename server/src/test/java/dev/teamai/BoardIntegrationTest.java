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
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardStatus;
import dev.teamai.board.CardView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BoardIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void memberCreatesCardReadsItAndLinksOnlySameTeamCardSessions() {
		TeamInfo.Created team = post("/api/teams", null, Map.of("name", "계획판팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		MemberInfo jimin = post("/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "지민", "agent", "claude-code"), MemberInfo.class);
		MemberInfo seojun = post("/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "서준", "agent", "codex"), MemberInfo.class);
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);

		// 카드 없이 먼저 열린 담당자의 일반 세션은 카드에 연결되지 않아야 한다.
		String unlinkedSessionId = "unlinked-" + UUID.randomUUID();
		post("/v1/events", jiminKey, new IncomingEvent("b-0-" + unlinkedSessionId, "SessionStart", "claude-code",
				unlinkedSessionId, Instant.now().minusSeconds(30), null, null, null, null, "startup", null, null, null),
				Map.class);

		// 서준(기록 키)이 설명·담당자·마감일·파일 범위를 넣어 카드를 만든다.
		CardView created = post("/api/teams/" + team.id() + "/cards", seojunKey,
				Map.of("title", "로그인 API 고치기", "description", "토큰 만료 시 401 응답을 정리한다.", "assigneeId", jimin.id(),
						"dueDate", "2026-12-01", "fileScope",
						List.of("auth/**", " server/src/main/java/dev/teamai/team/** ", "")),
				CardView.class);
		assertThat(created.status()).isEqualTo(CardStatus.TODO);
		assertThat(created.description()).isEqualTo("토큰 만료 시 401 응답을 정리한다.");
		assertThat(created.dueDate()).hasToString("2026-12-01");
		assertThat(created.fileScope()).containsExactly("auth/**", "server/src/main/java/dev/teamai/team/**");
		assertThat(created.assignee().name()).isEqualTo("지민");
		assertThat(created.assignee().agent()).isEqualTo("claude-code");
		assertThat(created.assignee().session()).isNull();
		assertThat(created.sessions()).isEmpty();

		// 단건 조회(SessionStart 훅이 호출하는 API)도 같은 팀 기록 키로 읽힌다.
		CardView single = getCard(created.id(), jiminKey);
		assertThat(single.title()).isEqualTo("로그인 API 고치기");
		assertThat(single.description()).isEqualTo("토큰 만료 시 401 응답을 정리한다.");

		// 할 일 → 진행 중: 아직 카드에 연결된 세션이 없으므로 담당자 세션은 비어 있다.
		CardView inProgressBeforeLink = move(created.id(), jiminKey, "IN_PROGRESS");
		assertThat(inProgressBeforeLink.assignee().session()).isNull();

		// 지민이 이 카드로 세션을 시작하면 카드에 연결되고 진행 중 세션 상태와 목록에 나타난다.
		String linkedSessionId = "linked-" + UUID.randomUUID();
		Instant startedAt = Instant.now();
		post("/v1/events", jiminKey,
				new IncomingEvent("b-1-" + linkedSessionId, "SessionStart", "claude-code", linkedSessionId, startedAt,
						null, null, null, null, "startup", null, null, null, created.id().toString()),
				Map.class);
		post("/v1/sessions/" + linkedSessionId + "/summary", jiminKey, Map.of("summary", "만료 토큰 401 처리를 추가함"),
				Map.class);

		CardView linked = getCard(created.id(), team.teamKey());
		assertThat(linked.assignee().session()).isNotNull();
		assertThat(linked.assignee().session().sessionId()).isEqualTo(linkedSessionId);
		assertThat(linked.assignee().session().active()).isTrue();
		assertThat(linked.sessions()).singleElement().satisfies(s -> {
			assertThat(s.sessionId()).isEqualTo(linkedSessionId);
			assertThat(s.active()).isTrue();
			assertThat(s.summary()).isEqualTo("만료 토큰 401 처리를 추가함");
			assertThat(s.lastEventAt()).isNotNull();
		});

		// 세션이 종료되면 카드의 세션 상태도 종료로 바뀐다.
		post("/v1/events", jiminKey, new IncomingEvent("b-2-" + linkedSessionId, "SessionEnd", "claude-code",
				linkedSessionId, startedAt.plusSeconds(10), null, null, null, null, null, "exit", null, null),
				Map.class);
		CardView afterEnd = getCard(created.id(), jiminKey);
		assertThat(afterEnd.assignee().session().active()).isFalse();
		assertThat(afterEnd.sessions()).singleElement().satisfies(s -> assertThat(s.active()).isFalse());

		move(created.id(), team.teamKey(), "IN_REVIEW");
		move(created.id(), seojunKey, "DONE");

		// 다시 읽어도 상태와 연결된 세션이 남아 있다.
		List<CardView> board = list(team.id(), team.teamKey());
		assertThat(board).singleElement().satisfies(c -> {
			assertThat(c.status()).isEqualTo(CardStatus.DONE);
			assertThat(c.sessions()).hasSize(1);
		});
	}

	@Test
	void ignoresForeignOrMissingCardIdOnSessionStartAndProtectsSingleCardEndpoint() {
		TeamInfo.Created team = post("/api/teams", null, Map.of("name", "우리팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		TeamInfo.Created other = post("/api/teams", null, Map.of("name", "남의팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		MemberInfo outsider = post("/api/teams/" + other.id() + "/members", other.teamKey(),
				Map.of("name", "외부인", "agent", "claude-code"), MemberInfo.class);
		String outsiderKey = issueKey(other, outsider);

		CardView ourCard = post("/api/teams/" + team.id() + "/cards", team.teamKey(), Map.of("title", "우리 카드"),
				CardView.class);

		// 다른 팀원이 우리 카드 ID로 SessionStart를 보내도 세션만 기록되고 우리 카드에는 연결되지 않는다.
		String foreignSessionId = "foreign-" + UUID.randomUUID();
		post("/v1/events", outsiderKey,
				new IncomingEvent("f-1-" + foreignSessionId, "SessionStart", "claude-code", foreignSessionId,
						Instant.now(), null, null, null, null, "startup", null, null, null, ourCard.id().toString()),
				Map.class);
		// 없는 카드 ID나 잘못된 문자열이 와도 이벤트를 거부하지 않고 세션만 기록한다.
		String missingCardSessionId = "missing-" + UUID.randomUUID();
		post("/v1/events", outsiderKey,
				new IncomingEvent("f-2-" + missingCardSessionId, "SessionStart", "claude-code", missingCardSessionId,
						Instant.now(), null, null, null, null, "startup", null, null, null,
						UUID.randomUUID().toString()),
				Map.class);
		String malformedCardSessionId = "malformed-" + UUID.randomUUID();
		post("/v1/events", outsiderKey,
				new IncomingEvent("f-3-" + malformedCardSessionId, "SessionStart", "claude-code",
						malformedCardSessionId, Instant.now(), null, null, null, null, "startup", null, null, null,
						"not-a-uuid"),
				Map.class);

		assertThat(getCard(ourCard.id(), team.teamKey()).sessions()).isEmpty();
		assertThatThrownBy(() -> getCard(ourCard.id(), outsiderKey))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> getCard(UUID.randomUUID(), team.teamKey()))
			.isInstanceOf(HttpClientErrorException.NotFound.class);
	}

	@Test
	void rejectsInProgressWithoutAssigneeForeignAssigneeAndOtherTeams() {
		TeamInfo.Created team = post("/api/teams", null, Map.of("name", "규칙팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		TeamInfo.Created other = post("/api/teams", null, Map.of("name", "남의팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		MemberInfo outsider = post("/api/teams/" + other.id() + "/members", other.teamKey(),
				Map.of("name", "외부인", "agent", "claude-code"), MemberInfo.class);
		String outsiderKey = issueKey(other, outsider);

		CardView noAssignee = post("/api/teams/" + team.id() + "/cards", team.teamKey(), Map.of("title", "담당자 없음"),
				CardView.class);
		assertThat(noAssignee.assignee()).isNull();
		assertThatThrownBy(() -> move(noAssignee.id(), team.teamKey(), "IN_PROGRESS"))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);

		assertThatThrownBy(() -> post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "남의 팀원", "assigneeId", outsider.id()), CardView.class))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);

		assertThatThrownBy(() -> list(team.id(), outsiderKey)).isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> move(noAssignee.id(), outsiderKey, "DONE"))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> list(team.id(), "tai_m_wrong")).isInstanceOf(HttpClientErrorException.Unauthorized.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return post("/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private CardView move(UUID cardId, String key, String status) {
		return http.patch()
			.uri("/api/cards/{id}/status", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("status", status))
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
