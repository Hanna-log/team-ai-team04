package dev.teamai;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** demo/05 AI 안 쓰는 팀원: 등록에서 none, 팀 키로 에이전트 바꾸기(권한·검증·나간 팀원·감사 기록). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MemberAgentIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void memberCanBeRegisteredOrChangedToNoAi() {
		TeamInfo.Created team = createTeam();
		Res harin = call(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "최하린", "agent", "none"));
		assertThat(harin.status()).isEqualTo(201);
		assertThat(harin.body().get("agent")).isEqualTo("none");

		Map<?, ?> yejun = call(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "김예준", "agent", "claude-code")).body();
		String path = "/api/teams/" + team.id() + "/members/" + yejun.get("id") + "/agent";
		String memberKey = (String) call(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + yejun.get("id") + "/keys",
				team.teamKey(), null).body().get("key");

		// 기록 키로는 못 바꾸고, 모르는 값은 400
		assertThat(call(HttpMethod.PUT, path, memberKey, Map.of("agent", "none")).status()).isEqualTo(403);
		assertThat(call(HttpMethod.PUT, path, team.teamKey(), Map.of("agent", "cursor")).status()).isEqualTo(400);

		Res changed = call(HttpMethod.PUT, path, team.teamKey(), Map.of("agent", "none"));
		assertThat(changed.status()).isEqualTo(200);
		assertThat(changed.body().get("agent")).isEqualTo("none");
		assertThat(changed.body().get("keyPrefix")).isNotNull();
		// 같은 값으로 다시 불러도 200이고 감사 기록은 한 줄
		assertThat(call(HttpMethod.PUT, path, team.teamKey(), Map.of("agent", "none")).status()).isEqualTo(200);
		Map<?, ?> listed = call(HttpMethod.GET, "/api/teams/" + team.id() + "/members", team.teamKey(), null).list()
			.stream()
			.map(Map.class::cast)
			.filter(m -> m.get("id").equals(yejun.get("id")))
			.findFirst()
			.orElseThrow();
		assertThat(listed.get("agent")).isEqualTo("none");
		List<?> audit = call(HttpMethod.GET, "/api/teams/" + team.id() + "/audit?action=MEMBER_AGENT_CHANGED",
				team.teamKey(), null).list();
		assertThat(audit).hasSize(1);
		assertThat(((Map<?, ?>) audit.getFirst()).get("detail")).isEqualTo("claude-code → none");

		// 나간 팀원은 400, 다른 팀 키는 403
		TeamInfo.Created other = createTeam();
		assertThat(call(HttpMethod.PUT, path, other.teamKey(), Map.of("agent", "codex")).status()).isEqualTo(403);
		call(HttpMethod.DELETE, "/api/teams/" + team.id() + "/members/" + yejun.get("id"), team.teamKey(), null);
		assertThat(call(HttpMethod.PUT, path, team.teamKey(), Map.of("agent", "codex")).status()).isEqualTo(400);
	}

	// ---- 도움 ----

	record Res(int status, Map<?, ?> body, List<?> list) {
	}

	private Res call(HttpMethod method, String path, String key, Object body) {
		RestClient.RequestBodySpec spec = http.method(method)
			.uri(path)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON);
		if (body != null) {
			spec.body(body);
		}
		return spec.exchange((req, res) -> {
			String raw = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			Map<?, ?> map = null;
			List<?> list = null;
			if (res.getStatusCode().is2xxSuccessful() && !raw.isBlank()) {
				var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
				Object parsed = mapper.readValue(raw, Object.class);
				map = parsed instanceof Map<?, ?> m ? m : null;
				list = parsed instanceof List<?> l ? l : null;
			}
			return new Res(res.getStatusCode().value(), map, list);
		});
	}

	private TeamInfo.Created createTeam() {
		return http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", "에이전트팀-" + UUID.randomUUID().toString().substring(0, 8)))
			.retrieve()
			.body(TeamInfo.Created.class);
	}

}
