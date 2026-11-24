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
	void memberCreatesCardAndMovesItThroughStatusesWithAssigneeSession() {
		TeamInfo.Created team = post("/api/teams", null, Map.of("name", "계획판팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		MemberInfo jimin = post("/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "지민", "agent", "claude-code"), MemberInfo.class);
		MemberInfo seojun = post("/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "서준", "agent", "codex"), MemberInfo.class);
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);

		// 지민의 AI 세션이 열려 있다.
		String sessionId = "sess-" + UUID.randomUUID();
		post("/v1/events", jiminKey, new IncomingEvent("b-1-" + sessionId, "SessionStart", "claude-code", sessionId,
				Instant.now(), null, null, null, null, "startup", null, null, null), Map.class);

		// 서준(기록 키)이 담당자·마감일·파일 범위를 넣어 카드를 만든다.
		CardView created = post("/api/teams/" + team.id() + "/cards", seojunKey,
				Map.of("title", "로그인 API 고치기", "assigneeId", jimin.id(), "dueDate", "2026-12-01", "fileScope",
						List.of("auth/**", " server/src/main/java/dev/teamai/team/** ", "")),
				CardView.class);
		assertThat(created.status()).isEqualTo(CardStatus.TODO);
		assertThat(created.dueDate()).hasToString("2026-12-01");
		assertThat(created.fileScope()).containsExactly("auth/**", "server/src/main/java/dev/teamai/team/**");
		assertThat(created.assignee().name()).isEqualTo("지민");
		assertThat(created.assignee().agent()).isEqualTo("claude-code");

		// 할 일 → 진행 중 → 리뷰 중 → 완료. 팀 키로도 옮길 수 있다.
		CardView inProgress = move(created.id(), jiminKey, "IN_PROGRESS");
		assertThat(inProgress.assignee().session()).isNotNull();
		assertThat(inProgress.assignee().session().sessionId()).isEqualTo(sessionId);
		assertThat(inProgress.assignee().session().active()).isTrue();
		move(created.id(), team.teamKey(), "IN_REVIEW");
		move(created.id(), seojunKey, "DONE");

		// 다시 읽어도 상태가 남아 있다.
		List<CardView> board = list(team.id(), team.teamKey());
		assertThat(board).singleElement().satisfies(c -> assertThat(c.status()).isEqualTo(CardStatus.DONE));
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
