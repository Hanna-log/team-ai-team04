package dev.teamai;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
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

/**
 * ui/02 나간 팀원 흔적: 지금 팀원을 고르거나 세는 API(기록 수신 상태, 지금 팀원 목록, 지금 작업 중, 홈 인원 수)에서는 빠지고, 지난 기록(세션, 매일
 * 요약)에는 '나간 팀원'으로 남는다. 디스코드 대신 가짜 HTTP 서버.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "teamai.digest.scheduler.enabled=false", "teamai.digest.webhook-prefixes=http://127.0.0.1:" })
class LeftMemberIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	HttpServer fake;

	final List<String> hits = new CopyOnWriteArrayList<>();

	@BeforeEach
	void setUp() throws Exception {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		fake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		fake.createContext("/", ex -> {
			hits.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			ex.sendResponseHeaders(204, -1);
			ex.close();
		});
		fake.start();
	}

	@AfterEach
	void tearDown() {
		fake.stop(0);
	}

	@Test
	void leftMemberDropsOutOfCurrentMemberApisButStaysLabelledInRecords() {
		TeamInfo.Created team = createTeam();
		MemberInfo yejun = addMember(team, "김예준");
		MemberInfo seo = addMember(team, "박서연");
		String key = issueKey(team, yejun);
		String seoKey = issueKey(team, seo);
		String s = "s-" + UUID.randomUUID();
		event(key, Map.of("event", "SessionStart", "sessionId", s));
		event(key, Map.of("event", "Stop", "sessionId", s, "changedFiles", List.of("src/a.txt")));
		call(HttpMethod.POST, "/v1/sessions/" + s + "/summary", key, Map.of("summary", "로그인 화면 고침"));
		event(seoKey, Map.of("event", "SessionStart", "sessionId", "s-" + UUID.randomUUID()));
		assertThat(recordStatusMembers(team)).contains(yejun.id().toString(), seo.id().toString());

		call(HttpMethod.DELETE, "/api/teams/" + team.id() + "/members/" + yejun.id(), team.teamKey(), null);
		// 같은 이름으로 다시 들어온 새 팀원: 매일 요약에서 옛 기록과 한 칸에 섞이면 안 된다.
		MemberInfo again = addMember(team, "김예준");
		String againKey = issueKey(team, again);
		String s2 = "s-" + UUID.randomUUID();
		event(againKey, Map.of("event", "SessionStart", "sessionId", s2));
		call(HttpMethod.POST, "/v1/sessions/" + s2 + "/summary", againKey, Map.of("summary", "새로 온 작업"));

		// 시작하기·기록 연결 확인의 팀원 상태: 지금 팀원만
		assertThat(recordStatusMembers(team)).doesNotContain(yejun.id().toString())
			.contains(seo.id().toString(), again.id().toString());
		// 담당자·@부르기·거르기 후보: 지금 팀원만(서버에서 거름). 기본 목록은 이름·표시용으로 나간 팀원까지.
		assertThat(ids(call(HttpMethod.GET, "/api/teams/" + team.id() + "/members?current=true", seoKey, null).list()))
			.doesNotContain(yejun.id().toString())
			.contains(seo.id().toString(), again.id().toString());
		assertThat(ids(call(HttpMethod.GET, "/api/teams/" + team.id() + "/members", team.teamKey(), null).list()))
			.contains(yejun.id().toString());
		// IntelliJ 확장이 받는 지금 작업 중 목록과 홈 인원 수: 지금 팀원만
		List<?> entries = (List<?>) call(HttpMethod.GET, "/api/teams/" + team.id() + "/working-now", seoKey, null)
			.body()
			.get("entries");
		assertThat(entries.toString()).doesNotContain(yejun.id().toString());
		assertThat(call(HttpMethod.GET, "/api/teams/" + team.id() + "/home", seoKey, null).body().get("memberCount"))
			.isEqualTo(2);
		// 지난 세션은 남는다.
		assertThat(call(HttpMethod.GET, "/api/teams/" + team.id() + "/sessions", seoKey, null).raw()).contains(s);

		// 매일 요약: 지난 24시간 기록은 남고 '(나간 팀원)'이 붙으며, 같은 이름의 새 팀원과 따로 묶인다.
		String hook = "http://127.0.0.1:" + fake.getAddress().getPort() + "/api/webhooks/left/secret-token";
		call(HttpMethod.PATCH, "/api/teams/" + team.id() + "/digest", team.teamKey(), Map.of("webhookUrl", hook));
		assertThat(call(HttpMethod.POST, "/api/teams/" + team.id() + "/digest/test", team.teamKey(), null).status())
			.isEqualTo(200);
		String digest = String.join("\n", hits);
		assertThat(digest).contains("__김예준 (나간 팀원)__", "로그인 화면 고침", "__김예준__", "새로 온 작업");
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
			String raw = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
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

	private static List<String> ids(List<?> list) {
		return list.stream().map(m -> String.valueOf(((Map<?, ?>) m).get("id"))).toList();
	}

	private List<String> recordStatusMembers(TeamInfo.Created team) {
		return call(HttpMethod.GET, "/api/teams/" + team.id() + "/record-status", team.teamKey(), null).list()
			.stream()
			.map(m -> String.valueOf(((Map<?, ?>) m).get("memberId")))
			.toList();
	}

	private void event(String key, Map<String, Object> fields) {
		Map<String, Object> body = new HashMap<>(fields);
		body.put("eventId", "e-" + UUID.randomUUID());
		body.putIfAbsent("agent", "claude-code");
		body.put("occurredAt", Instant.now().toString());
		assertThat(call(HttpMethod.POST, "/v1/events", key, body).status()).isEqualTo(202);
	}

	private TeamInfo.Created createTeam() {
		return http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", "나간팀원팀-" + UUID.randomUUID().toString().substring(0, 8)))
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
			.uri("/api/teams/" + team.id() + "/members/" + m.id() + "/keys")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(new ParameterizedTypeReference<TeamInfo.IssuedKey>() {
			})
			.key();
	}

}
