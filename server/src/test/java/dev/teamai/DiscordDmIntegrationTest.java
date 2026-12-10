package dev.teamai;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 디스코드 봇이 켜져 있을 때 카드 댓글 부르기: {@code @이름}은 그 사람에게만 1:1 메시지(DM), DM이 막혔거나 아이디가 없으면 팀 채널로,
 * {@code @전체}는 팀 채널에 한 번(쓴 사람 빼고 모두 부름). 디스코드 API와 웹훅은 테스트 안의 가짜 HTTP 서버가 받는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "teamai.digest.scheduler.enabled=false", "teamai.digest.webhook-prefixes=http://127.0.0.1:",
				"teamai.web-url=http://web.test", "teamai.alerts.retry-delays-ms=10,10",
				"teamai.discord.bot-token=test-bot-token" })
class DiscordDmIntegrationTest {

	static final String JIMIN_DISCORD = "111111111111111111";

	/** 이 아이디로 DM 방을 열면 디스코드가 거절한다(받는 사람이 DM을 막아 둠). */
	static final String BLOCKED_DISCORD = "999999999999999999";

	record Hit(String path, String auth, String body) {
	}

	record Member(UUID id, String key) {
	}

	static final List<Hit> hits = new CopyOnWriteArrayList<>();

	static final HttpServer fake = startFake();

	@DynamicPropertySource
	static void discordApi(DynamicPropertyRegistry registry) {
		registry.add("teamai.discord.api-base", () -> "http://127.0.0.1:" + fake.getAddress().getPort() + "/discord");
	}

	static HttpServer startFake() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", ex -> {
				String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				String path = ex.getRequestURI().getPath();
				hits.add(new Hit(path, ex.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION), body));
				if (path.endsWith("/users/@me/channels")) {
					if (body.contains(BLOCKED_DISCORD)) {
						ex.sendResponseHeaders(403, -1);
					}
					else {
						byte[] out = "{\"id\":\"dm-channel-1\"}".getBytes(StandardCharsets.UTF_8);
						ex.getResponseHeaders().add("Content-Type", "application/json");
						ex.sendResponseHeaders(200, out.length);
						ex.getResponseBody().write(out);
					}
				}
				else {
					ex.sendResponseHeaders(204, -1);
				}
				ex.close();
			});
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	@AfterAll
	static void stopFake() {
		fake.stop(0);
	}

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		hits.clear();
	}

	@Test
	void nameMentionGoesToDmOnlyAndFallsBackToChannel() {
		TeamInfo.Created team = team("디엠팀", "dm");
		Member seung = member(team, "승현");
		Member jimin = member(team, "지민");
		Member blocked = member(team, "수민");
		Member noId = member(team, "민재");
		put("/api/me/discord", jimin.key(), Map.of("discordUserId", JIMIN_DISCORD));
		put("/api/me/discord", blocked.key(), Map.of("discordUserId", BLOCKED_DISCORD));
		String cardId = (String) card(team, "로그인 토큰 재발급", seung).get("id");

		post("/api/cards/" + cardId + "/comments", seung.key(), Map.of("body", "@지민 테스트 봐 주세요"));
		Hit dm = await("/discord/channels/dm-channel-1/messages", 1).getFirst();
		assertThat(dm.auth()).isEqualTo("Bot test-bot-token");
		assertThat(dm.body()).contains("💬 지민 승현이 #", "로그인 토큰 재발급", "\"parse\":[]")
			.doesNotContain("<@");
		assertThat(hitsFor("/discord/users/@me/channels")).first()
			.satisfies(h -> assertThat(h.body()).contains(JIMIN_DISCORD));
		pause();
		assertThat(hitsFor("/api/webhooks/dm/")).as("DM으로 갔으면 채널에는 안 올린다").isEmpty();

		// DM을 막아 둔 사람은 다시 시도한 뒤 채널로, 디스코드 아이디가 없는 사람은 바로 채널로.
		post("/api/cards/" + cardId + "/comments", seung.key(), Map.of("body", "@수민 @민재 확인 부탁"));
		List<Hit> channel = await("/api/webhooks/dm/", 2);
		assertThat(channel).anySatisfy(h -> assertThat(h.body()).contains("<@" + BLOCKED_DISCORD + "> 수민"));
		assertThat(channel).anySatisfy(h -> assertThat(h.body()).contains("💬 민재 승현이"));
		assertThat(noId.id()).isNotNull();
	}

	@Test
	void everyoneGoesToChannelOnceCallingTeammatesExceptAuthor() {
		TeamInfo.Created team = team("전체팀", "all");
		Member seung = member(team, "승현");
		Member jimin = member(team, "지민");
		Member sumin = member(team, "수민");
		put("/api/me/discord", jimin.key(), Map.of("discordUserId", JIMIN_DISCORD));
		put("/api/me/discord", seung.key(), Map.of("discordUserId", "222222222222222222"));
		String cardId = (String) card(team, "배포 준비", seung).get("id");

		post("/api/cards/" + cardId + "/comments", seung.key(), Map.of("body", "@전체 오늘 배포해요 @지민"));
		Hit hit = await("/api/webhooks/all/", 1).getFirst();
		assertThat(hit.body()).contains("📢 ", "<@" + JIMIN_DISCORD + "> 지민", "수민", "승현이 #", "팀 전체를 불렀어요",
				"\"users\":[\"" + JIMIN_DISCORD + "\"]");
		assertThat(hit.body()).as("쓴 사람은 부르지 않는다").doesNotContain("222222222222222222");
		pause();
		assertThat(hitsFor("/api/webhooks/all/")).hasSize(1);
		assertThat(hitsFor("/discord/")).as("@전체는 DM으로 보내지 않는다").isEmpty();

		// @everyone도 같은 뜻, 단어 중간(@전체회의)은 팀 전체 부르기가 아니다.
		post("/api/cards/" + cardId + "/comments", jimin.key(), Map.of("body", "@Everyone 확인했어요"));
		assertThat(await("/api/webhooks/all/", 2).get(1).body()).contains("📢", "지민이 #");
		post("/api/cards/" + cardId + "/comments", jimin.key(), Map.of("body", "@전체회의 때 얘기해요"));
		pause();
		assertThat(hitsFor("/api/webhooks/all/")).hasSize(2);
		assertThat(sumin.id()).isNotNull();
	}

	private void pause() {
		try {
			Thread.sleep(700);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private List<Hit> await(String pathPart, int count) {
		long until = System.currentTimeMillis() + 8_000;
		while (hitsFor(pathPart).size() < count && System.currentTimeMillis() < until) {
			try {
				Thread.sleep(50);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		assertThat(hitsFor(pathPart)).hasSizeGreaterThanOrEqualTo(count);
		return hitsFor(pathPart);
	}

	private List<Hit> hitsFor(String pathPart) {
		return hits.stream().filter(h -> h.path().contains(pathPart)).toList();
	}

	private Map<?, ?> card(TeamInfo.Created team, String title, Member assignee) {
		return post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assignee.id(), "fileScope", List.of()));
	}

	private TeamInfo.Created team(String name, String hook) {
		TeamInfo.Created t = http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name + "-" + UUID.randomUUID().toString().substring(0, 8)))
			.retrieve()
			.body(TeamInfo.Created.class);
		patch("/api/teams/" + t.id() + "/digest", t.teamKey(), Map.of("webhookUrl",
				"http://127.0.0.1:" + fake.getAddress().getPort() + "/api/webhooks/" + hook + "/token", "enabled", false));
		return t;
	}

	private Member member(TeamInfo.Created team, String name) {
		MemberInfo m = http.post()
			.uri("/api/teams/" + team.id() + "/members")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name, "agent", "claude-code"))
			.retrieve()
			.body(MemberInfo.class);
		String key = http.post()
			.uri("/api/teams/" + team.id() + "/members/" + m.id() + "/keys")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(TeamInfo.IssuedKey.class)
			.key();
		return new Member(m.id(), key);
	}

	private Map<?, ?> post(String path, String key, Object body) {
		return http.post().uri(path).contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).body(body).retrieve().body(Map.class);
	}

	private Map<?, ?> put(String path, String key, Object body) {
		return http.put().uri(path).contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).body(body).retrieve().body(Map.class);
	}

	private Map<?, ?> patch(String path, String key, Object body) {
		return http.patch().uri(path).contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).body(body).retrieve().body(Map.class);
	}

}
