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

/** 내 설정의 AI별 작업 모델·노력치: 본인 개인 키로만 읽고 쓰고, 빈 값은 '내 기본값'(null), 허용 목록 검사, 팀 경계. */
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
		for (String k : List.of("claudeCode", "claudeCodeEffort", "codex", "codexEffort", "antigravity")) {
			assertThat(empty.body().containsKey(k)).isTrue();
			assertThat(empty.body().get(k)).isNull();
		}
		// 요약 횟수는 처음에 every(답변이 끝날 때마다, 원래 방식)다.
		assertThat(empty.body().get("summaryFrequency")).isEqualTo("every");

		Map<String, Object> body = new HashMap<>();
		body.put("claudeCode", "  sonnet ");
		body.put("claudeCodeEffort", "high");
		body.put("codex", "");
		body.put("codexEffort", null);
		body.put("antigravity", "gemini-4-hydrogen-high");
		Res saved = call(HttpMethod.PUT, "/api/me/models", yejunKey, body);
		assertThat(saved.status()).isEqualTo(200);
		assertThat(saved.body().get("claudeCode")).isEqualTo("sonnet");
		assertThat(saved.body().get("claudeCodeEffort")).isEqualTo("high");
		assertThat(saved.body().get("codex")).isNull();
		assertThat(saved.body().get("antigravity")).isEqualTo("gemini-4-hydrogen-high");

		Res read = call(HttpMethod.GET, "/api/me/models", yejunKey, null);
		assertThat(read.body().get("claudeCode")).isEqualTo("sonnet");
		assertThat(read.body().get("claudeCodeEffort")).isEqualTo("high");

		// 다른 팀원은 내 값을 보지 못하고 자기 값(빈 값)만 본다. 팀원 목록에도 실리지 않는다.
		assertThat(call(HttpMethod.GET, "/api/me/models", jiminKey, null).body().get("claudeCode")).isNull();
		List<?> listed = call(HttpMethod.GET, "/api/teams/" + team.id() + "/members", jiminKey, null).list();
		assertThat(listed).allSatisfy(m -> assertThat(((Map<?, ?>) m).containsKey("claudeCode")).isFalse());

		// 팀 키로는 읽지도 쓰지도 못한다(본인 것만). 키 없음은 401.
		assertThat(call(HttpMethod.GET, "/api/me/models", team.teamKey(), null).status()).isEqualTo(403);
		assertThat(call(HttpMethod.PUT, "/api/me/models", team.teamKey(), Map.of("claudeCode", "opus")).status())
			.isEqualTo(403);
		Integer anonymous = http.get().uri("/api/me/models").exchange((req, res) -> res.getStatusCode().value());
		assertThat(anonymous).isEqualTo(401);

		// 허용 목록에 없는 값은 400이고 저장된 값은 그대로다.
		for (Map<String, Object> bad : List.<Map<String, Object>>of(Map.of("claudeCode", "sonnet-typo"),
				Map.of("claudeCode", "default"), Map.of("claudeCodeEffort", "max"), Map.of("codex", "o3"),
				Map.of("codexEffort", "minimal"), Map.of("antigravity", "Gemini 4 Neon (High)"),
				Map.of("codex", "gpt-6-luna", "codexEffort", "ultra"))) {
			assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, bad).status()).as(bad.toString()).isEqualTo(400);
		}
		assertThat(call(HttpMethod.GET, "/api/me/models", yejunKey, null).body().get("claudeCode")).isEqualTo("sonnet");

		// Codex 모델과 그 모델이 받는 노력치. 빠진 칸은 비움(내 기본값)으로 저장한다.
		Res codex = call(HttpMethod.PUT, "/api/me/models", yejunKey,
				Map.of("codex", "gpt-6.2-sol", "codexEffort", "ultra"));
		assertThat(codex.status()).isEqualTo(200);
		assertThat(codex.body().get("codex")).isEqualTo("gpt-6.2-sol");
		assertThat(codex.body().get("codexEffort")).isEqualTo("ultra");
		assertThat(codex.body().get("claudeCode")).isNull();
		// 모델은 비우고 노력치만 고를 수도 있다.
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("codexEffort", "medium")).status())
			.isEqualTo(200);

		// 요약 횟수: reduced로 바꾸면 남고, 이 칸을 빼고 모델만 올려도(옛 키트) 그대로다. 목록에 없는 값은 400.
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("summaryFrequency", "reduced")).body()
			.get("summaryFrequency")).isEqualTo("reduced");
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("claudeCode", "haiku")).body()
			.get("summaryFrequency")).isEqualTo("reduced");
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("summaryFrequency", "sometimes")).status())
			.isEqualTo(400);
		assertThat(call(HttpMethod.GET, "/api/me/models", yejunKey, null).body().get("summaryFrequency"))
			.isEqualTo("reduced");
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("summaryFrequency", "minimal")).body()
			.get("summaryFrequency")).isEqualTo("minimal");
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("summaryFrequency", "every")).body()
			.get("summaryFrequency")).isEqualTo("every");
		assertThat(call(HttpMethod.GET, "/api/me/models", jiminKey, null).body().get("summaryFrequency"))
			.isEqualTo("every");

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

	@Test
	void optionsListComesFromServer() {
		TeamInfo.Created team = createTeam();
		String key = memberKey(team, "김예준");
		Res options = call(HttpMethod.GET, "/api/agent-model-options", key, null);
		assertThat(options.status()).isEqualTo(200);
		List<?> claude = (List<?>) options.body().get("claudeCodeModels");
		assertThat(claude).anySatisfy(o -> assertThat(((Map<?, ?>) o).get("value")).isEqualTo("sonnet"));
		List<?> codex = (List<?>) options.body().get("codexModels");
		Map<?, ?> luna = codex.stream()
			.map(Map.class::cast)
			.filter(m -> "gpt-6-luna".equals(m.get("value")))
			.findFirst()
			.orElseThrow();
		assertThat(((List<?>) luna.get("efforts")).contains("ultra")).isFalse();
		assertThat(((List<?>) luna.get("efforts")).contains("max")).isTrue();
		assertThat((List<?>) options.body().get("claudeCodeEfforts")).hasSize(4);
		// 팀 키로도 읽힌다(목록일 뿐 개인 값이 없다). 키 없으면 401.
		assertThat(call(HttpMethod.GET, "/api/agent-model-options", team.teamKey(), null).status()).isEqualTo(200);
		Integer anonymous = http.get()
			.uri("/api/agent-model-options")
			.exchange((req, res) -> res.getStatusCode().value());
		assertThat(anonymous).isEqualTo(401);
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
