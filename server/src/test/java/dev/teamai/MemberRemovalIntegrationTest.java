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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** team/01 팀원 내보내기: 키·웹 세션 401, 카드 담당 없음과 활동, 기록 유지와 나간 팀원 표시, 지금 작업 중에서 빠짐, 권한, 두 번, 다시 추가. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MemberRemovalIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void removedMemberLosesAccessKeepsHistoryAndLeavesWorkingNow() {
		TeamInfo.Created team = createTeam();
		MemberInfo yejun = addMember(team, "김예준");
		MemberInfo seo = addMember(team, "박서연");
		String key = issueKey(team, yejun);
		String seoKey = issueKey(team, seo);
		assertThat(call(HttpMethod.PUT, "/api/me/discord", key, Map.of("discordUserId", "123456789012345678"))
			.status()).isEqualTo(200);
		String cookie = login(key);
		assertThat(cookieGet("/api/me", cookie)).isEqualTo(200);

		Map<?, ?> card = call(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "로그인", "assigneeId", yejun.id(), "fileScope", List.of("src/auth/**"))).body();
		call(HttpMethod.PATCH, "/api/cards/" + card.get("id") + "/status", team.teamKey(), Map.of("status", "IN_PROGRESS"));
		String s = "s-" + UUID.randomUUID();
		event(key, Map.of("event", "SessionStart", "sessionId", s));
		event(key, Map.of("event", "Stop", "sessionId", s, "changedFiles", List.of("src/auth/A.java")));
		event(key, Map.of("event", "HumanWork", "agent", "git", "sessionId", "git-human", "changedFiles",
				List.of("src/b.txt")));
		call(HttpMethod.POST, "/api/cards/" + card.get("id") + "/comments", key, Map.of("body", "남길 댓글"));
		assertThat(workingNowMembers(team)).contains(yejun.id().toString());

		// 개인 키·연동 키로는 못 내보낸다.
		assertThat(call(HttpMethod.DELETE, member(team, yejun), seoKey, null).status()).isEqualTo(403);
		String integration = (String) call(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key",
				team.teamKey(), null).body().get("key");
		assertThat(call(HttpMethod.DELETE, member(team, yejun), integration, null).status()).isEqualTo(403);

		assertThat(call(HttpMethod.DELETE, member(team, yejun), team.teamKey(), null).status()).isEqualTo(204);

		// 바로 401
		assertThat(call(HttpMethod.GET, "/api/me", key, null).status()).isEqualTo(401);
		assertThat(cookieGet("/api/me", cookie)).isEqualTo(401);
		assertThat(event(key, Map.of("event", "Stop", "sessionId", s))).isEqualTo(401);

		// 카드: 담당 없음 + 활동, 댓글은 남음
		Map<?, ?> after = call(HttpMethod.GET, "/api/teams/" + team.id() + "/cards", team.teamKey(), null).list()
			.stream()
			.map(Map.class::cast)
			.filter(c -> c.get("id").equals(card.get("id")))
			.findFirst()
			.orElseThrow();
		assertThat(after.get("assignee")).isNull();
		assertThat(after.get("activities").toString()).contains("fromMemberName=김예준");
		assertThat(call(HttpMethod.GET, "/api/cards/" + card.get("id") + "/thread", seoKey, null).raw())
			.contains("남길 댓글");

		// 지난 세션은 남고, 팀원 목록에 나간 때가 보이며 디스코드 아이디는 지워졌다.
		assertThat(call(HttpMethod.GET, "/api/teams/" + team.id() + "/sessions", team.teamKey(), null).raw())
			.contains(s, "김예준");
		Map<?, ?> listed = members(team).stream()
			.filter(m -> m.get("id").equals(yejun.id().toString()))
			.findFirst()
			.orElseThrow();
		assertThat(listed.get("removedAt")).isNotNull();
		assertThat(listed.get("discordUserId")).isNull();
		assertThat(listed.get("keyPrefix")).isNull();

		// 지금 작업 중에서 빠지고, 새 카드 담당자로 고를 수 없다.
		assertThat(workingNowMembers(team)).doesNotContain(yejun.id().toString());
		assertThat(call(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "x", "assigneeId", yejun.id())).status()).isEqualTo(400);
		// 키를 다시 발급할 수도 없다.
		assertThat(call(HttpMethod.POST, member(team, yejun) + "/keys", team.teamKey(), null).status()).isEqualTo(400);

		// 두 번 내보내도 오류 없이 끝난다.
		assertThat(call(HttpMethod.DELETE, member(team, yejun), team.teamKey(), null).status()).isEqualTo(204);

		// 같은 이름으로 다시 추가하면 새 팀원이다.
		MemberInfo again = addMember(team, "김예준");
		assertThat(again.id()).isNotEqualTo(yejun.id());
		assertThat(members(team).stream().filter(m -> "김예준".equals(m.get("name")))).hasSize(2);
		assertThat(call(HttpMethod.GET, "/api/me", issueKey(team, again), null).status()).isEqualTo(200);
	}

	@Test
	void otherTeamAndUnknownMemberAreNotFoundOrForbidden() {
		TeamInfo.Created a = createTeam();
		TeamInfo.Created b = createTeam();
		MemberInfo bMember = addMember(b, "남");
		// 우리 팀 키로 다른 팀 경로: 403
		assertThat(call(HttpMethod.DELETE, member(b, bMember), a.teamKey(), null).status()).isEqualTo(403);
		// 우리 팀 경로에 다른 팀 팀원: 404
		assertThat(call(HttpMethod.DELETE, "/api/teams/" + a.id() + "/members/" + bMember.id(), a.teamKey(), null)
			.status()).isEqualTo(404);
		assertThat(members(b).getFirst().get("removedAt")).isNull();
	}

	// ---- 도움 ----

	record Res(int status, String raw, Map<?, ?> body, List<?> list) {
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
			return new Res(res.getStatusCode().value(), raw, map, list);
		});
	}

	private int event(String key, Map<String, Object> fields) {
		Map<String, Object> body = new HashMap<>(fields);
		body.put("eventId", "e-" + UUID.randomUUID());
		body.putIfAbsent("agent", "claude-code");
		body.put("occurredAt", Instant.now().toString());
		return call(HttpMethod.POST, "/v1/events", key, body).status();
	}

	private List<String> workingNowMembers(TeamInfo.Created team) {
		List<?> entries = (List<?>) call(HttpMethod.GET, "/api/teams/" + team.id() + "/working-now", team.teamKey(),
				null).body().get("entries");
		return entries.stream().map(e -> String.valueOf(((Map<?, ?>) e).get("memberId"))).toList();
	}

	private List<Map<?, ?>> members(TeamInfo.Created team) {
		return call(HttpMethod.GET, "/api/teams/" + team.id() + "/members", team.teamKey(), null).list()
			.stream()
			.<Map<?, ?>>map(m -> (Map<?, ?>) m)
			.toList();
	}

	private static String member(TeamInfo.Created team, MemberInfo m) {
		return "/api/teams/" + team.id() + "/members/" + m.id();
	}

	private String login(String key) {
		return http.post()
			.uri("/api/session")
			.header(HttpHeaders.ORIGIN, "http://localhost:" + port)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("key", key))
			.exchange((req, res) -> res.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";")[0]);
	}

	private int cookieGet(String path, String cookie) {
		return http.get()
			.uri(path)
			.header(HttpHeaders.COOKIE, cookie)
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private TeamInfo.Created createTeam() {
		return http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", "내보내기팀-" + UUID.randomUUID().toString().substring(0, 8)))
			.retrieve()
			.body(TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team, String name) {
		return http.post()
			.uri("/api/teams/" + team.id() + "/members")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name, "agent", "claude-code"))
			.retrieve()
			.body(MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo m) {
		return http.post()
			.uri(member(team, m) + "/keys")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(new ParameterizedTypeReference<TeamInfo.IssuedKey>() {
			})
			.key();
	}

}
