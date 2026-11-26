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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** 요청 수 상한(키별·IP별, 429와 Retry-After)과 틀린 키 막기·풀림. 상한은 작은 값으로 바꿔 검사한다. */
@ExtendWith(OutputCaptureExtension.class)
@Import({ TestcontainersConfiguration.class, RequestLimitIntegrationTest.ClockConfig.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "teamai.rate-limit.per-key-per-minute=5", "teamai.rate-limit.per-ip-per-minute=8",
				"teamai.rate-limit.bad-key-per-minute=3", "teamai.rate-limit.bad-key-block-minutes=10" })
class RequestLimitIntegrationTest {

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

	@LocalServerPort
	int port;

	@Autowired
	MovableClock clock;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		// 테스트마다 새 창에서 시작한다.
		clock.now = clock.now.plus(Duration.ofHours(1));
	}

	@Test
	void perKeyLimitReturns429WithRetryAfterThenRecoversInNextWindow() {
		String ip = "203.0.113.10";
		TeamInfo.Created team = createTeam(ip);
		String key = issueKey(team, ip);
		String otherIp = "203.0.113.11";
		for (int i = 0; i < 5; i++) {
			assertThat(me(key, i % 2 == 0 ? ip : otherIp).getStatusCode().value()).isEqualTo(200);
		}
		// 같은 키는 IP를 바꿔도 막힌다.
		ResponseEntity<String> limited = me(key, "203.0.113.12");
		assertThat(limited.getStatusCode().value()).isEqualTo(429);
		long retryAfter = Long.parseLong(limited.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
		assertThat(retryAfter).isBetween(1L, 60L);

		clock.now = clock.now.plusSeconds(60);
		assertThat(me(key, ip).getStatusCode().value()).isEqualTo(200);
	}

	@Test
	void perIpLimitReturns429ForAnyKeyFromThatIp() {
		String ip = "203.0.113.20";
		for (int i = 0; i < 8; i++) {
			assertThat(get("/api/me", null, ip).getStatusCode().value()).isEqualTo(401);
		}
		ResponseEntity<String> limited = get("/api/me", null, ip);
		assertThat(limited.getStatusCode().value()).isEqualTo(429);
		assertThat(limited.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotBlank();
		// 다른 IP는 그대로다.
		assertThat(get("/api/me", null, "203.0.113.21").getStatusCode().value()).isEqualTo(401);
	}

	@Test
	void repeatedWrongKeysBlockTheIpForTenMinutesWithoutLoggingTheKey(CapturedOutput output) {
		String ip = "203.0.113.30";
		TeamInfo.Created team = createTeam("198.51.100.1");
		String goodKey = issueKey(team, "198.51.100.1");
		String wrong = "tai_m_wrongwrongwrong" + UUID.randomUUID();
		for (int i = 0; i < 3; i++) {
			assertThat(me(wrong, ip).getStatusCode().value()).isEqualTo(401);
		}
		ResponseEntity<String> blocked = me(goodKey, ip);
		assertThat(blocked.getStatusCode().value()).isEqualTo(429);
		assertThat(Long.parseLong(blocked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER))).isBetween(540L, 600L);
		assertThat(output.getOut()).contains("틀린 키 막기").contains(ip).doesNotContain(wrong);

		clock.now = clock.now.plus(Duration.ofMinutes(9));
		assertThat(me(goodKey, ip).getStatusCode().value()).isEqualTo(429);
		clock.now = clock.now.plus(Duration.ofMinutes(1));
		assertThat(me(goodKey, ip).getStatusCode().value()).isEqualTo(200);
	}

	private ResponseEntity<String> me(String key, String ip) {
		return get("/api/me", key, ip);
	}

	private ResponseEntity<String> get(String path, String key, String ip) {
		var spec = http.get().uri(path).header("X-Forwarded-For", ip);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		return spec.exchange((req, res) -> ResponseEntity.status(res.getStatusCode())
			.headers(res.getHeaders())
			.body(new String(res.getBody().readAllBytes())));
	}

	private TeamInfo.Created createTeam(String ip) {
		return http.post()
			.uri("/api/teams")
			.header("X-Forwarded-For", ip)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", "상한팀-" + UUID.randomUUID()))
			.retrieve()
			.body(TeamInfo.Created.class);
	}

	private String issueKey(TeamInfo.Created team, String ip) {
		MemberInfo member = http.post()
			.uri("/api/teams/" + team.id() + "/members")
			.header("X-Forwarded-For", ip)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", "상한원", "agent", "claude-code"))
			.retrieve()
			.body(MemberInfo.class);
		return http.post()
			.uri("/api/teams/" + team.id() + "/members/" + member.id() + "/keys")
			.header("X-Forwarded-For", ip)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(TeamInfo.IssuedKey.class)
			.key();
	}

}
