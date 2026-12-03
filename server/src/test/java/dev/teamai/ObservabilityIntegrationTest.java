package dev.teamai;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import dev.teamai.observability.TeamAiMetrics;
import example.teamai.TeamAiMetricsSender;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

@Import({TestcontainersConfiguration.class, ObservabilityIntegrationTest.Fixture.class})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"teamai.observability.enabled=true", "teamai.observability.cleanup-delay-ms=100",
		"teamai.digest.scheduler.enabled=false", "teamai.rate-limit.bad-key-per-minute=100"})
class ObservabilityIntegrationTest {

	private static final long NOW = 1_800_000_010;
	private static final long START = 1_799_999_970;
	private static final String INGEST = "/v1/observability/buckets";
	private static final String FIRST = """
			{"startSecond":1799999970,"requests":2,"errors":1,"latencyCounts":[0,0,0,0,1,1,0,0,0]}
			""";

	@TestConfiguration(proxyBeanMethods = false)
	static class Fixture {
		@Bean
		TestClock clock() {
			return new TestClock();
		}

		@Bean
		TeamAiMetricsSender sender(TestClock clock) {
			return new TeamAiMetricsSender(clock);
		}

		@Bean
		FilterRegistrationBean<TeamAiMetricsSender> sampleFilter(TeamAiMetricsSender sender) {
			var registration = new FilterRegistrationBean<>(sender);
			registration.addUrlPatterns("/sample");
			return registration;
		}

		@Bean
		org.springframework.boot.web.servlet.ServletRegistrationBean<jakarta.servlet.http.HttpServlet> sampleApp() {
			return new org.springframework.boot.web.servlet.ServletRegistrationBean<>(new jakarta.servlet.http.HttpServlet() {
				@Override
				protected void doGet(jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response) {
					response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
				}
			}, "/sample");
		}
	}

	static class TestClock extends Clock {
		final AtomicLong seconds = new AtomicLong(NOW);
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { return Instant.ofEpochSecond(seconds.get()); }
	}

	@LocalServerPort int port;
	@Autowired TestClock clock;
	@Autowired TeamAiMetricsSender sender;
	@Autowired JdbcClient sql;
	@Autowired TeamAiMetrics teamAiMetrics;
	@Autowired MeterRegistry meterRegistry;

	RestClient http;

	@BeforeEach
	void setUp() {
		clock.seconds.set(NOW);
		http = RestClient.create("http://localhost:" + port);
	}

	@Test
	void collectionAndReadAreIsolatedAndOnlyTeamKeyManagesSettings() {
		Team a = team();
		Team b = team();
		String member = memberKey(a);
		assertThat(call(HttpMethod.PUT, a.path(), member, Map.of("mode", "BASIC")).status()).isEqualTo(403);
		assertThat(call(HttpMethod.GET, b.path(), member, null).status()).isEqualTo(403);
		try {
			assertThat(basic(a)).isEqualTo(204);
			assertThat(basic(b)).isEqualTo(204);
			String key = issue(a);
			String bKey = issue(b);
			assertThat(upload(a.key(), FIRST)).isEqualTo(401);
			assertThat(upload(member, FIRST)).isEqualTo(401);
			assertThat(call(HttpMethod.GET, a.path(), key, null).status()).isEqualTo(401);
			assertThat(call(HttpMethod.POST, a.path() + "/key", key, null).status()).isEqualTo(401);
			assertThat(call(HttpMethod.POST, "/v1/events", key, Map.of("eventId", "observability-key",
					"event", "SessionStart", "agent", "claude-code", "sessionId", "metrics",
					"timestamp", Instant.ofEpochSecond(NOW).toString())).status()).isEqualTo(401);
			assertThat(upload(key, FIRST)).isEqualTo(204);
			assertThat(upload(key, FIRST)).isEqualTo(204);
			assertThat(upload(key, FIRST.replace("\"errors\":1", "\"errors\":0"))).isEqualTo(409);
			var points = read(a, member).path("points");
			assertThat(points.size()).isEqualTo(1);
			assertThat(points.get(0).path("requests").intValue()).isEqualTo(2);
			assertThat(points.get(0).path("errors").intValue()).isEqualTo(1);
			assertThat(points.get(0).path("p95Millis").intValue()).isEqualTo(250);
			assertThat(read(b, b.key()).path("points").size()).isZero();
			assertThat(upload(bKey, FIRST.replace("\"errors\":1", "\"errors\":0"))).isEqualTo(204);
			assertThat(read(b, b.key()).path("points").get(0).path("errors").intValue()).isZero();

			String rotated = issue(a);
			assertThat(rotated).isNotEqualTo(key);
			assertThat(sql.sql("select key_hash from team_observability where team_id = :id")
					.param("id", UUID.fromString(a.id())).query(String.class).single())
					.isEqualTo(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
							.digest(rotated.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
			assertThat(upload(key, FIRST)).isEqualTo(401);
			assertThat(upload(rotated, FIRST)).isEqualTo(204);
			assertThat(call(HttpMethod.DELETE, a.path() + "/key", member, null).status()).isEqualTo(403);
			assertThat(call(HttpMethod.DELETE, a.path() + "/key", a.key(), null).status()).isEqualTo(204);
			assertThat(upload(rotated, FIRST)).isEqualTo(401);

			// 감사 기록(ops/01): 관측 켜기와 수집 전용 키 발급·폐기가 남고 키 값은 없다.
			var audit = call(HttpMethod.GET, "/api/teams/" + a.id() + "/audit", a.key(), null);
			assertThat(audit.status()).isEqualTo(200);
			String auditText = audit.body().toString();
			assertThat(auditText).contains("OBSERVABILITY_CHANGED", "INGEST_KEY_ISSUED", "INGEST_KEY_REVOKED")
				.doesNotContain(key, rotated, "tai_o_");
			// 삭제 예정 팀의 수집 전용 키는 바로 막힌다.
			String bRotated = issue(b);
			assertThat(call(HttpMethod.POST, "/api/teams/" + b.id() + "/deletion", b.key(),
					Map.of("confirmName", "관측 팀")).status()).isEqualTo(200);
			assertThat(upload(bRotated, FIRST.replace("\"errors\":1", "\"errors\":0"))).isEqualTo(401);
			assertThat(call(HttpMethod.POST, "/api/team-restore", null, Map.of("key", b.key())).status()).isEqualTo(200);
			assertThat(upload(bRotated, FIRST.replace("\"errors\":1", "\"errors\":0"))).isEqualTo(204);
		}
		catch (java.security.NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
		finally {
			off(a);
			off(b);
		}
	}

	@Test
	void slotLimitHoldsUnderConcurrentRegistrationAndRotationDoesNotConsumeAnotherSlot() throws Exception {
		List<Team> teams = IntStream.range(0, 6).mapToObj(i -> team()).toList();
		try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
			var start = new CountDownLatch(1);
			var registration = teams.stream().map(team -> workers.submit(() -> {
				start.await();
				return basic(team);
			})).toList();
			start.countDown();
			var statuses = new java.util.ArrayList<Integer>();
			for (var result : registration) {
				statuses.add(result.get(15, TimeUnit.SECONDS));
			}
			assertThat(statuses).containsExactlyInAnyOrder(204, 204, 204, 409, 409, 409);
			Team active = teams.get(statuses.indexOf(204));
			Team waiting = teams.get(statuses.indexOf(409));
			assertThat(issue(active)).isNotEqualTo(issue(active));
			assertThat(basic(active)).isEqualTo(204);
			assertThat(basic(waiting)).isEqualTo(409);
			off(active);
			assertThat(basic(waiting)).isEqualTo(204);
		}
		finally {
			teams.forEach(this::off);
		}
	}

	@Test
	void reducedCapacityCountsExistingHigherSlots() {
		Team a = team();
		Team b = team();
		Team c = team();
		Team waiting = team();
		try {
			// 기존 5슬롯 배포에서 남아 있던 배정.
			seedSlot(a, 2);
			seedSlot(b, 4);
			seedSlot(c, 5);
			assertThat(basic(waiting)).isEqualTo(409);
			assertThat(basic(c)).isEqualTo(204);
			off(c);
			assertThat(basic(waiting)).isEqualTo(204);
		}
		finally {
			List.of(a, b, c, waiting).forEach(this::off);
		}
	}

	@Test
	void acceptsOnlyBoundedCompletedWindowsAndExpiresStoredRows() throws Exception {
		Team a = team();
		try {
			assertThat(basic(a)).isEqualTo(204);
			String key = issue(a);
			assertThat(upload(key, FIRST.replace("1799999970", Long.toString(START - 7 * 86400)))).isEqualTo(400);
			assertThat(upload(key, FIRST.replace("1799999970", "1800000000"))).isEqualTo(400);
			assertThat(upload(key, FIRST.replace("1799999970", "1799999971"))).isEqualTo(400);
			assertThat(upload(key, FIRST.replace("\"requests\":2", "\"requests\":2.1"))).isEqualTo(400);
			assertThat(upload(key, FIRST.replace("\"errors\":1", "\"errors\":3"))).isEqualTo(400);
			assertThat(upload(key, FIRST.replace("\"errors\":1", "\"errors\":1,\"labels\":{}"))).isEqualTo(400);
			assertThat(upload(key, FIRST.replace("1,1", "1,0"))).isEqualTo(400);
			assertThat(upload(key, FIRST + " ".repeat(1024))).isEqualTo(413);
			clock.seconds.set(START + 25);
			assertThat(upload(key, FIRST)).isEqualTo(204);
			clock.seconds.set(START + 7 * 86400);
			assertThat(upload(key, FIRST)).isEqualTo(204);
			assertThat(bucketExists(a)).isTrue();
			clock.seconds.set(START + 7 * 86400 + 1);
			for (int tick = 0; tick < 40 && bucketExists(a); tick++) {
				Thread.sleep(100);
			}
			assertThat(bucketExists(a)).isFalse();
		}
		finally {
			off(a);
		}
	}

	@Test
	void externalModeRevokesKeyHidesPointsAndRetainsRowsUntilExpiry() {
		Team a = team();
		try {
			assertThat(basic(a)).isEqualTo(204);
			String key = issue(a);
			assertThat(upload(key, FIRST)).isEqualTo(204);
			String member = memberKey(a);
			for (String url : List.of("javascript:alert(1)", "https://auth@grafana.example/d/abc",
					"https://grafana.example/d/abc?token=secret")) {
				assertThat(external(a, "GRAFANA", url)).isEqualTo(400);
			}
			String grafana = "https://grafana.example/d/abc/my-app";
			assertThat(call(HttpMethod.PUT, a.path(), a.key(), Map.of("mode", "EXTERNAL", "provider", "GRAFANA",
					"dashboardUrl", grafana, "token", "example")).status()).isEqualTo(400);
			assertThat(external(a, "GRAFANA", grafana)).isEqualTo(204);
			assertThat(upload(key, FIRST)).isEqualTo(401);
			var external = read(a, member);
			assertThat(external.path("settings").path("dashboardUrl").asString()).isEqualTo(grafana);
			assertThat(external.path("keyActive").booleanValue()).isFalse();
			assertThat(external.path("points").size()).isZero();
			assertThat(bucketExists(a)).isTrue();
			assertThat(external(a, "DATADOG", "https://app.datadoghq.eu/dashboard/abc")).isEqualTo(204);
			assertThat(basic(a)).isEqualTo(204);
			var basic = read(a, member);
			assertThat(basic.path("settings").path("dashboardUrl").isNull()).isTrue();
			assertThat(basic.path("points").size()).isEqualTo(1);
			assertThat(issue(a)).isNotEqualTo(key);
		}
		finally {
			off(a);
		}
	}

	@Test
	void springBootSenderPublishesFirstObservedRequest() throws Exception {
		Team a = team();
		try {
			assertThat(basic(a)).isEqualTo(204);
			String key = issue(a);
			clock.seconds.set(START);
			assertThat(call(HttpMethod.GET, "/sample", null, null).status()).isEqualTo(503);
			clock.seconds.set(START + 30);
			sender.publish(URI.create("http://localhost:" + port + INGEST), key);
			var points = read(a, memberKey(a)).path("points");
			assertThat(points.size()).isEqualTo(1);
			assertThat(points.get(0).path("requests").intValue()).isEqualTo(1);
			assertThat(points.get(0).path("errors").intValue()).isEqualTo(1);
			assertThat(points.get(0).path("p95Millis").intValue()).isPositive();
		}
		finally {
			off(a);
		}
	}

	@Test
	void teamAiMetricsExposeTeamMemberAndSessionCounts() {
		teamAiMetrics.refresh();
		double teamsBefore = meterRegistry.get("teamai.teams.total").gauge().value();
		double membersBefore = meterRegistry.get("teamai.members.total").gauge().value();
		double sessionsBefore = meterRegistry.get("teamai.sessions.total").gauge().value();

		Team a = team();
		String mKey = memberKey(a);
		assertThat(call(HttpMethod.POST, "/v1/events", mKey, Map.of(
				"eventId", "metrics-" + UUID.randomUUID(),
				"event", "SessionStart",
				"agent", "claude-code",
				"sessionId", "s-" + UUID.randomUUID(),
				"timestamp", Instant.ofEpochSecond(NOW).toString())).status()).isEqualTo(202);

		teamAiMetrics.refresh();
		assertThat(meterRegistry.get("teamai.teams.total").gauge().value()).isEqualTo(teamsBefore + 1);
		assertThat(meterRegistry.get("teamai.members.total").gauge().value()).isEqualTo(membersBefore + 1);
		assertThat(meterRegistry.get("teamai.sessions.total").gauge().value()).isEqualTo(sessionsBefore + 1);
	}

	private void seedSlot(Team team, int slot) {
		sql.sql("insert into team_observability (team_id, mode, slot) values (:id, 'BASIC', :slot)")
				.param("id", UUID.fromString(team.id())).param("slot", slot).update();
	}

	private boolean bucketExists(Team team) {
		return sql.sql("select exists(select 1 from observability_bucket where team_id = :id)")
				.param("id", UUID.fromString(team.id())).query(Boolean.class).single();
	}

	private Team team() {
		var response = call(HttpMethod.POST, "/api/teams", null, Map.of("name", "관측 팀"));
		assertThat(response.status()).isEqualTo(201);
		return new Team(response.body().path("id").asString(), response.body().path("teamKey").asString());
	}

	private String memberKey(Team team) {
		var members = "/api/teams/" + team.id() + "/members";
		var member = call(HttpMethod.POST, members, team.key(), Map.of("name", "관측 팀원", "agent", "claude-code"));
		return call(HttpMethod.POST, members + "/" + member.body().path("id").asString() + "/keys",
				team.key(), null).body().path("key").asString();
	}

	private int basic(Team team) {
		return call(HttpMethod.PUT, team.path(), team.key(), Map.of("mode", "BASIC")).status();
	}

	private void off(Team team) {
		assertThat(call(HttpMethod.PUT, team.path(), team.key(), Map.of("mode", "OFF")).status()).isEqualTo(204);
	}

	private int external(Team team, String provider, String url) {
		return call(HttpMethod.PUT, team.path(), team.key(),
				Map.of("mode", "EXTERNAL", "provider", provider, "dashboardUrl", url)).status();
	}

	private String issue(Team team) {
		var response = call(HttpMethod.POST, team.path() + "/key", team.key(), null);
		assertThat(response.status()).isEqualTo(201);
		return response.body().path("key").asString();
	}

	private JsonNode read(Team team, String key) {
		var response = call(HttpMethod.GET, team.path(), key, null);
		assertThat(response.status()).isEqualTo(200);
		return response.body();
	}

	private int upload(String key, String json) {
		return call(HttpMethod.POST, INGEST, key, json).status();
	}

	private Response call(HttpMethod method, String path, String key, Object body) {
		var request = http.method(method).uri(path);
		if (key != null) {
			request.headers(headers -> headers.setBearerAuth(key));
		}
		if (body != null) {
			request.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return request.exchange((req, response) -> new Response(response.getStatusCode().value(),
				response.getHeaders().getContentType() == null ? null : response.bodyTo(JsonNode.class)));
	}

	private record Response(int status, JsonNode body) {}
	private record Team(String id, String key) {
		String path() {
			return "/api/teams/" + id + "/observability";
		}
	}
}
