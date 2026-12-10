package dev.teamai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** 웹 세션 쿠키(ADR 0013): 쿠키 속성, 쿠키로 API, 만료·로그아웃·재발급 뒤 401, CSRF(Origin) 403, Bearer 유지, 로그인 틀린 키 막기. */
@Import({ TestcontainersConfiguration.class, WebSessionIntegrationTest.ClockConfig.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "teamai.rate-limit.bad-key-per-minute=10")
class WebSessionIntegrationTest {

	static class MovableClock extends Clock {

		volatile Instant now = Instant.parse("2026-11-27T00:00:00Z");

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}

	}

	@TestConfiguration
	static class ClockConfig {

		@Bean
		MovableClock movableClock() {
			return new MovableClock();
		}

	}

	record Res(int status, HttpHeaders headers) {
	}

	@LocalServerPort
	int port;

	@Autowired
	MovableClock clock;

	RestClient http;

	String origin;

	String ip;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		origin = "http://localhost:" + port;
		clock.now = clock.now.plus(Duration.ofHours(1));
		ip = "198.51.100." + (int) (Math.random() * 200 + 2);
	}

	@Test
	void loginSetsHostOnlyHttpOnlyStrictCookieThatIsNotTheKeyAndWorksForApis() {
		TeamInfo.Created team = createTeam();
		MemberInfo member = addMember(team);
		String memberKey = issueKey(team, member);

		Res login = login(memberKey);
		assertThat(login.status()).isEqualTo(204);
		String setCookie = login.headers().getFirst(HttpHeaders.SET_COOKIE);
		assertThat(setCookie).startsWith("__Host-teamai_session=tai_s_")
			.contains("Path=/")
			.contains("Secure")
			.contains("HttpOnly")
			.contains("SameSite=Strict")
			.doesNotContain("Domain")
			.doesNotContain(memberKey);
		String cookie = cookieOf(login);
		assertThat(cookie).doesNotContain(memberKey);

		assertThat(cookieCall(HttpMethod.GET, "/api/me", cookie, null, null).status()).isEqualTo(200);
		// 개인 키 세션은 그 팀원 권한: 댓글 쓰기 되고, 팀 키 일(팀원 추가)은 403.
		Map<?, ?> card = bearer(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "쿠키 카드"), Map.class);
		assertThat(cookieCall(HttpMethod.POST, "/api/cards/" + card.get("id") + "/comments", cookie, origin,
				Map.of("body", "쿠키 댓글")).status()).isEqualTo(201);
		assertThat(cookieCall(HttpMethod.POST, "/api/teams/" + team.id() + "/members", cookie, origin,
				Map.of("name", "x", "agent", "codex")).status()).isEqualTo(403);
		// Bearer는 그대로 된다.
		assertThat(bearer(HttpMethod.GET, "/api/me", memberKey, null, Map.class)).containsKey("team");
	}

	@Test
	void teamKeySessionHasTeamKeyRightsAndEndsWhenTeamKeyIsReissued() {
		TeamInfo.Created team = createTeam();
		String cookie = cookieOf(login(team.teamKey()));
		assertThat(cookieCall(HttpMethod.POST, "/api/teams/" + team.id() + "/members", cookie, origin,
				Map.of("name", "쿠키로 추가", "agent", "codex")).status()).isEqualTo(201);

		bearer(HttpMethod.POST, "/api/teams/" + team.id() + "/team-key", team.teamKey(), null, Map.class);
		assertThat(cookieCall(HttpMethod.GET, "/api/me", cookie, null, null).status()).isEqualTo(401);
	}

	@Test
	void memberKeyReissueEndsSessionsMadeWithThatKey() {
		TeamInfo.Created team = createTeam();
		MemberInfo member = addMember(team);
		String cookie = cookieOf(login(issueKey(team, member)));
		assertThat(cookieCall(HttpMethod.GET, "/api/me", cookie, null, null).status()).isEqualTo(200);

		issueKey(team, member);
		assertThat(cookieCall(HttpMethod.GET, "/api/me", cookie, null, null).status()).isEqualTo(401);
	}

	@Test
	void logoutDeletesSessionAndClearsCookie() {
		TeamInfo.Created team = createTeam();
		String cookie = cookieOf(login(team.teamKey()));
		Res out = cookieCall(HttpMethod.DELETE, "/api/session", cookie, origin, null);
		assertThat(out.status()).isEqualTo(204);
		assertThat(out.headers().getFirst(HttpHeaders.SET_COOKIE)).startsWith("__Host-teamai_session=;")
			.contains("Max-Age=0");
		assertThat(cookieCall(HttpMethod.GET, "/api/me", cookie, null, null).status()).isEqualTo(401);
	}

	@Test
	void sessionEndsAfterSevenIdleDaysOrFourteenDaysInAll() {
		TeamInfo.Created team = createTeam();
		String idle = cookieOf(login(team.teamKey()));
		clock.now = clock.now.plus(Duration.ofDays(7)).plusSeconds(1);
		assertThat(cookieCall(HttpMethod.GET, "/api/me", idle, null, null).status()).isEqualTo(401);

		String used = cookieOf(login(team.teamKey()));
		for (int i = 0; i < 3; i++) {
			clock.now = clock.now.plus(Duration.ofDays(5));
			assertThat(cookieCall(HttpMethod.GET, "/api/me", used, null, null).status()).as("day %d", (i + 1) * 5)
				.isEqualTo(i < 2 ? 200 : 401);
		}
	}

	@Test
	void cookieRequestsThatChangeStateNeedOurOrigin() {
		TeamInfo.Created team = createTeam();
		String cookie = cookieOf(login(team.teamKey()));
		String path = "/api/teams/" + team.id() + "/members";
		Map<String, String> body = Map.of("name", "csrf", "agent", "codex");
		assertThat(cookieCall(HttpMethod.POST, path, cookie, "https://evil.example", body).status()).isEqualTo(403);
		assertThat(cookieCall(HttpMethod.POST, path, cookie, null, body).status()).isEqualTo(403);
		assertThat(cookieCall(HttpMethod.DELETE, "/api/session", cookie, "https://evil.example", null).status())
			.isEqualTo(403);
		// 읽기는 Origin 없이도 된다. 같은 주소면 쓰기도 된다.
		assertThat(cookieCall(HttpMethod.GET, path, cookie, null, null).status()).isEqualTo(200);
		assertThat(cookieCall(HttpMethod.POST, path, cookie, origin, body).status()).isEqualTo(201);
		// Bearer 요청은 Origin 없이 그대로 된다(훅·확장). 쿠키가 같이 와도 Bearer가 먼저다.
		Integer bearerStatus = http.post()
			.uri(path)
			.header("X-Forwarded-For", ip)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.header(HttpHeaders.COOKIE, cookie)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", "bearer", "agent", "codex"))
			.exchange((req, res) -> Integer.valueOf(res.getStatusCode().value()));
		assertThat(bearerStatus).isEqualTo(201);
	}

	@Test
	void wrongKeysAtLoginAreBlockedLikeBearer() {
		TeamInfo.Created team = createTeam();
		for (int i = 0; i < 10; i++) {
			assertThat(login("tai_m_wrong" + UUID.randomUUID()).status()).isEqualTo(401);
		}		assertThat(login(team.teamKey()).status()).isEqualTo(429);
		// 세션 토큰을 키처럼 넣어도 로그인되지 않는다.
		ip = "198.51.100.250";
		String cookie = cookieOf(login(team.teamKey()));
		assertThat(login(cookie.substring(cookie.indexOf('=') + 1)).status()).isEqualTo(401);
	}

	private Res login(String key) {
		return http.post()
			.uri("/api/session")
			.header("X-Forwarded-For", ip)
			.header(HttpHeaders.ORIGIN, origin)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("key", key))
			.exchange((req, res) -> new Res(res.getStatusCode().value(), res.getHeaders()));
	}

	private static String cookieOf(Res login) {
		assertThat(login.status()).isEqualTo(204);
		String setCookie = login.headers().getFirst(HttpHeaders.SET_COOKIE);
		return setCookie.substring(0, setCookie.indexOf(';'));
	}

	private Res cookieCall(HttpMethod method, String path, String cookie, String fromOrigin, Object body) {
		var spec = http.method(method).uri(path).header("X-Forwarded-For", ip).header(HttpHeaders.COOKIE, cookie);
		if (fromOrigin != null) {
			spec = spec.header(HttpHeaders.ORIGIN, fromOrigin);
		}
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.exchange((req, res) -> new Res(res.getStatusCode().value(), res.getHeaders()));
	}

	private <T> T bearer(HttpMethod method, String path, String key, Object body, Class<T> type) {
		var spec = http.method(method).uri(path).header("X-Forwarded-For", ip);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.retrieve().body(type);
	}

	private TeamInfo.Created createTeam() {
		return bearer(HttpMethod.POST, "/api/teams", null, Map.of("name", "쿠키팀-" + UUID.randomUUID()),
				TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team) {
		return bearer(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", "쿠키원", "agent", "claude-code"), MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return bearer(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(),
				null, TeamInfo.IssuedKey.class)
			.key();
	}

}
