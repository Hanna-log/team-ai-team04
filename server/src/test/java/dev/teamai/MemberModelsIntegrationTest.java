package dev.teamai;

import java.util.HashMap;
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

/** 내 설정의 AI별 작업 모델: 본인 기록 키로만 읽고 쓰고, 빈 값은 '내 기본값'(null), 모양 검사, 팀 경계. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MemberModelsIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void memberReadsAndWritesOnlyOwnModels() {
		TeamInfo.Created team = createTeam();
		String yejunKey = memberKey(team, "김예준");
		String jiminKey = memberKey(team, "박지민");

		// 처음에는 모두 비어 있다(내 기본값 따름).
		Res empty = call(HttpMethod.GET, "/api/me/models", yejunKey, null);
		assertThat(empty.status()).isEqualTo(200);
		assertThat(empty.body().get("claudeCode")).isNull();
		assertThat(empty.body().get("codex")).isNull();
		assertThat(empty.body().get("antigravity")).isNull();

		Map<String, Object> body = new HashMap<>();
		body.put("claudeCode", "  sonnet ");
		body.put("codex", "");
		body.put("antigravity", "Orchestrator (Neon)");
		Res saved = call(HttpMethod.PUT, "/api/me/models", yejunKey, body);
		assertThat(saved.status()).isEqualTo(200);
		assertThat(saved.body().get("claudeCode")).isEqualTo("sonnet");
		assertThat(saved.body().get("codex")).isNull();
		assertThat(saved.body().get("antigravity")).isEqualTo("Orchestrator (Neon)");

		Res read = call(HttpMethod.GET, "/api/me/models", yejunKey, null);
		assertThat(read.body().get("claudeCode")).isEqualTo("sonnet");
		assertThat(read.body().get("antigravity")).isEqualTo("Orchestrator (Neon)");

		// 다른 팀원은 내 값을 보지 못하고 자기 값(빈 값)만 본다.
		assertThat(call(HttpMethod.GET, "/api/me/models", jiminKey, null).body().get("claudeCode")).isNull();
		// 팀원 목록에도 모델 값은 실리지 않는다.
		List<?> listed = call(HttpMethod.GET, "/api/teams/" + team.id() + "/members", jiminKey, null).list();
		assertThat(listed).allSatisfy(m -> assertThat(((Map<?, ?>) m).containsKey("claudeCode")).isFalse());

		// 팀 키로는 읽지도 쓰지도 못한다(본인 것만).
		assertThat(call(HttpMethod.GET, "/api/me/models", team.teamKey(), null).status()).isEqualTo(403);
		assertThat(call(HttpMethod.PUT, "/api/me/models", team.teamKey(), Map.of("claudeCode", "opus")).status())
			.isEqualTo(403);
		// 키 없음은 401.
		Integer anonymous = http.get().uri("/api/me/models").exchange((req, res) -> res.getStatusCode().value());
		assertThat(anonymous).isEqualTo(401);

		// 설정 파일을 깨뜨릴 문자·너무 긴 값은 400이고 저장된 값은 그대로다.
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("claudeCode", "sonnet\"\nx")).status())
			.isEqualTo(400);
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("codex", "a".repeat(101))).status())
			.isEqualTo(400);
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("codex", "-rf")).status()).isEqualTo(400);
		assertThat(call(HttpMethod.GET, "/api/me/models", yejunKey, null).body().get("claudeCode")).isEqualTo("sonnet");

		// 전체 ID·[1m] 별칭은 받는다. 빠진 칸은 비움(내 기본값)으로 저장한다.
		Res full = call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("claudeCode", "claude-sonnet-5-5[1m]"));
		assertThat(full.status()).isEqualTo(200);
		assertThat(full.body().get("claudeCode")).isEqualTo("claude-sonnet-5-5[1m]");
		assertThat(full.body().get("antigravity")).isNull();

		// 나간 팀원의 키는 401.
		TeamInfo.Created other = createTeam();
		Map<?, ?> harin = call(HttpMethod.POST, "/api/teams/" + other.id() + "/members", other.teamKey(),
				Map.of("name", "최하린", "agent", "codex")).body();
		String otherKey = (String) call(HttpMethod.POST,
				"/api/teams/" + other.id() + "/members/" + harin.get("id") + "/keys", other.teamKey(), null)
			.body()
			.get("key");
		call(HttpMethod.DELETE, "/api/teams/" + other.id() + "/members/" + harin.get("id"), other.teamKey(), null);
		assertThat(call(HttpMethod.GET, "/api/me/models", otherKey, null).status()).isEqualTo(401);
	}

	private String memberKey(TeamInfo.Created team, String name) {
		Map<?, ?> member = call(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", name, "agent", "claude-code")).body();
		return (String) call(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + member.get("id") + "/keys",
				team.teamKey(), null).body().get("key");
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
			.body(Map.of("name", "모델팀-" + UUID.randomUUID().toString().substring(0, 8)))
			.retrieve()
			.body(TeamInfo.Created.class);
	}

}
