package dev.teamai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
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

/**
 * 시범 운영 전 보완(ops/01) 통합 시험의 공통 바탕: 움직이는 시계, 요청마다 다른 접속 IP(X-Forwarded-For), 키별 HTTP 도우미.
 * 같은 설정이라 세 시험 클래스가 Spring 문맥 하나를 함께 쓴다.
 */
@Import({ TestcontainersConfiguration.class, OpsIntegrationSupport.ClockConfig.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "teamai.kit.latest-version=2026.12.11.1", "teamai.data.cleanup-initial-delay-ms=86400000",
				"teamai.rate-limit.bad-key-per-minute=10" })
abstract class OpsIntegrationSupport {

	static class MovableClock extends Clock {

		volatile Instant now = Instant.parse("2026-12-01T00:00:00Z");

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

		void advance(Duration d) {
			now = now.plus(d);
		}

	}

	@TestConfiguration
	static class ClockConfig {

		@Bean
		MovableClock movableClock() {
			return new MovableClock();
		}

	}

	record Res(int status, String body, HttpHeaders headers) {
	}

	@LocalServerPort
	int port;

	@Autowired
	MovableClock clock;

	RestClient http;

	/** 이 시험이 쓰는 접속 IP. 틀린 키 막기가 다른 시험에 번지지 않게 시험마다 바꾼다. */
	String ip;

	@BeforeEach
	void setUpOps() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		ip = "203.0." + (int) (Math.random() * 200 + 2) + "." + (int) (Math.random() * 200 + 2);
	}

	Res call(HttpMethod method, String path, String key, Object body) {
		var spec = http.method(method).uri(path).header("X-Forwarded-For", ip);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.exchange((req, res) -> {
			byte[] bytes = res.getBody().readAllBytes();
			return new Res(res.getStatusCode().value(), new String(bytes, java.nio.charset.StandardCharsets.UTF_8),
					res.getHeaders());
		});
	}

	<T> T ok(HttpMethod method, String path, String key, Object body, Class<T> type) {
		var spec = http.method(method).uri(path).header("X-Forwarded-For", ip);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.retrieve().body(type);
	}

	TeamInfo.Created createTeam(String name) {
		return ok(HttpMethod.POST, "/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()),
				TeamInfo.Created.class);
	}

	MemberInfo addMember(TeamInfo.Created team, String name) {
		return ok(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", name, "agent", "claude-code"), MemberInfo.class);
	}

	String issueKey(TeamInfo.Created team, MemberInfo member) {
		return ok(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(),
				null, TeamInfo.IssuedKey.class)
			.key();
	}

	String memberKey(TeamInfo.Created team, String name) {
		return issueKey(team, addMember(team, name));
	}

	/** 훅 이벤트 하나를 보낸다. {@code extra}는 kitVersion·sharePrompts·prompt·ruleFiles 같은 선택 칸. */
	void send(String memberKey, String event, String sessionId, Map<String, Object> extra) {
		Map<String, Object> body = new java.util.HashMap<>(Map.of("eventId", "e-" + UUID.randomUUID(), "event", event,
				"agent", "claude-code", "sessionId", sessionId, "occurredAt", clock.instant().toString()));
		body.putAll(extra);
		Res res = call(HttpMethod.POST, "/v1/events", memberKey, body);
		if (res.status() / 100 != 2) {
			throw new AssertionError("이벤트 보내기 실패 " + res.status() + " " + res.body());
		}
	}

	List<MemberInfo> members(TeamInfo.Created team) {
		return List.of(ok(HttpMethod.GET, "/api/teams/" + team.id() + "/members", team.teamKey(), null,
				MemberInfo[].class));
	}

	MemberInfo member(TeamInfo.Created team, String name) {
		return members(team).stream().filter(m -> m.name().equals(name)).findFirst().orElseThrow();
	}

}
