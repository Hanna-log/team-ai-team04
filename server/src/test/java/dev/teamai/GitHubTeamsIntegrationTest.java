package dev.teamai;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 여러 팀의 GitHub 저장소 설정(teamai.github.teams)과 브랜치의 이슈 번호로 카드 찾기. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql(statements = """
		insert into team (id, name, team_key_hash, created_at) values
			('7b94767b-f69c-4144-c478-b0e9bfdc1a48', 'GitHub 팀 A',
			'c72cea79dab0338b3b9a88cef75a1b64c56dc7595defcb5e10f7868dfdc928fa', now()),
			('8ca5878c-07ad-4255-d589-c1fac0ed2b59', 'GitHub 팀 B',
			'c6496f66849d5b30e2e399cbe33502c2f306ff2223427b2f6af554394dbcaf05', now())
		on conflict do nothing;
		""")
class GitHubTeamsIntegrationTest {

	private static final String TEAM_A = "7b94767b-f69c-4144-c478-b0e9bfdc1a48";
	private static final String TEAM_B = "8ca5878c-07ad-4255-d589-c1fac0ed2b59";
	private static final String KEY_A = "tai_t_aaaabbbbccccddddeeeeffffgggg1234";
	private static final String KEY_B = "tai_t_zyxwvutsrqponmlkjihgfedcba543210";
	private static final java.util.concurrent.atomic.AtomicReference<String> issue170 = new java.util.concurrent.atomic.AtomicReference<>(
			issue("team-a/app", 503, 170, "open", "2026-10-01T00:00:00Z"));
	private static final HttpServer github = github();

	@LocalServerPort
	int port;

	@DynamicPropertySource
	static void settings(DynamicPropertyRegistry properties) {
		properties.add("teamai.github.teams", () -> TEAM_A + ",team-a/app,501,token-a,^[a-z]+/(?:[a-z]+-)?(\\d{1,9})-\n"
				+ TEAM_B + ",team-b/app,777,token-b");
	}

	@TestBean(methodName = "fixtureClient")
	RestClient githubIssueHttp;

	static RestClient fixtureClient() {
		return RestClient.builder().baseUrl("http://127.0.0.1:" + github.getAddress().getPort()).build();
	}

	@AfterAll
	static void stopFixture() {
		github.stop(0);
	}

	@Test
	void eachTeamUsesItsOwnRepositoryAndToken() {
		assertThat(client(KEY_A).get().uri("/api/teams/" + TEAM_A + "/github").retrieve().body(Map.class))
			.containsEntry("repository", "team-a/app").containsEntry("ready", true);
		assertThat(client(KEY_B).get().uri("/api/teams/" + TEAM_B + "/github").retrieve().body(Map.class))
			.containsEntry("repository", "team-b/app").containsEntry("ready", true);
		assertThatThrownBy(() -> client(KEY_A).post().uri("/api/teams/" + TEAM_A + "/github/issues/search")
			.body(Map.of("query", "https://github.com/team-b/app/issues/165")).retrieve().body(Object.class))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);
		assertThat(connect(KEY_A, TEAM_A, 501).githubIssue().url()).isEqualTo("https://github.com/team-a/app/issues/165");
		assertThat(connect(KEY_B, TEAM_B, 777).githubIssue().url()).isEqualTo("https://github.com/team-b/app/issues/165");
	}

	@Test
	void issueNumberInBranchFindsTheCardOnlyForTeamsWithABranchPattern() {
		CardView card = connect(KEY_A, TEAM_A, 501);
		RestClient a = client(integrationKey(KEY_A, TEAM_A));
		assertThat(a.get().uri("/v1/pr-summary?branch={b}", "feat/user-165-login").retrieve().body(String.class))
			.contains("#" + card.number());
		assertThat(a.get().uri("/v1/pr-summary?branch={b}", "card-" + card.number() + "-x").retrieve()
			.body(String.class)).contains("#" + card.number());
		assertThatThrownBy(() -> a.get().uri("/v1/pr-summary?branch={b}", "develop").retrieve().body(String.class))
			.isInstanceOf(HttpClientErrorException.NotFound.class);
		assertThatThrownBy(() -> a.get().uri("/v1/pr-summary?branch={b}", "feat/user-999-none").retrieve()
			.body(String.class)).isInstanceOf(HttpClientErrorException.NotFound.class);

		Map<String, Object> review = a.post().uri("/v1/reviews").body(review("feat/user-165-login")).retrieve()
			.body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {
			});
		assertThat(review).containsEntry("ignored", false).containsEntry("cardNumber", card.number());
		assertThat(a.post().uri("/v1/reviews").body(review("develop")).retrieve().body(Map.class))
			.containsEntry("ignored", true);

		connect(KEY_B, TEAM_B, 777);
		RestClient b = client(integrationKey(KEY_B, TEAM_B));
		assertThatThrownBy(() -> b.get().uri("/v1/pr-summary?branch={b}", "feat/user-165-login").retrieve()
			.body(String.class)).isInstanceOf(HttpClientErrorException.NotFound.class);
	}

	@Test
	void aiSessionWithoutCardIsLinkedByTheIssueNumberInItsBranch() {
		CardView issueCard = connect(KEY_A, TEAM_A, 501);
		CardView other = client(KEY_A).post().uri("/api/teams/" + TEAM_A + "/cards").body(Map.of("title", "다른 작업"))
			.retrieve().body(CardView.class);
		String memberId = String.valueOf(client(KEY_A).post().uri("/api/teams/" + TEAM_A + "/members")
			.body(Map.of("name", "세션원-" + UUID.randomUUID().toString().substring(0, 8), "agent", "claude-code"))
			.retrieve().body(Map.class).get("id"));
		String memberKey = String.valueOf(client(KEY_A).post()
			.uri("/api/teams/" + TEAM_A + "/members/" + memberId + "/keys").retrieve().body(Map.class).get("key"));
		RestClient member = client(memberKey);
		String session = "branch-" + UUID.randomUUID();

		member.post().uri("/v1/events").body(event(session, "SessionStart", "develop")).retrieve().toBodilessEntity();
		assertThat(sessionsOf(issueCard)).isEmpty();

		member.post().uri("/v1/events").body(event(session, "Stop", "feat/user-165-login")).retrieve()
			.toBodilessEntity();
		assertThat(sessionsOf(issueCard)).containsExactly(session);
		// 이슈 브랜치에서 작업을 시작하면 손대지 않아도 진행 중이 된다.
		assertThat(java.util.Arrays.stream(client(KEY_A).get().uri("/api/teams/" + TEAM_A + "/cards").retrieve()
			.body(CardView[].class)).filter(c -> c.id().equals(issueCard.id())).findFirst().orElseThrow().status())
			.isEqualTo(dev.teamai.board.CardStatus.IN_PROGRESS);

		member.post().uri("/v1/events").body(event(session, "Stop", "card-" + other.number() + "-x")).retrieve()
			.toBodilessEntity();
		assertThat(sessionsOf(issueCard)).containsExactly(session);
		assertThat(sessionsOf(other)).isEmpty();
	}

	@Test
	void issueEventsCreateAndCloseCardsWithTheIntegrationKey() {
		RestClient a = client(integrationKey(KEY_A, TEAM_A));
		var opened = a.post().uri("/v1/github/issues/170/sync").retrieve().toEntity(CardView.class);
		assertThat(opened.getStatusCode().value()).isEqualTo(200);
		CardView card = opened.getBody();
		assertThat(card.githubIssue().number()).isEqualTo(170);
		assertThat(card.status()).isNotEqualTo(dev.teamai.board.CardStatus.DONE);
		assertThat(a.post().uri("/v1/github/issues/170/sync").retrieve().body(CardView.class).id()).isEqualTo(card.id());

		issue170.set(issue("team-a/app", 503, 170, "closed", "2026-10-02T00:00:00Z"));
		CardView closed = a.post().uri("/v1/github/issues/170/sync").retrieve().body(CardView.class);
		assertThat(closed.id()).isEqualTo(card.id());
		assertThat(closed.status()).isEqualTo(dev.teamai.board.CardStatus.DONE);

		assertThat(a.post().uri("/v1/github/issues/171/sync").retrieve().toBodilessEntity().getStatusCode().value())
			.isEqualTo(204);
		assertThatThrownBy(() -> client(KEY_A).post().uri("/v1/github/issues/170/sync").retrieve().toBodilessEntity())
			.isInstanceOf(HttpClientErrorException.class);
	}

	private java.util.List<String> sessionsOf(CardView card) {
		return client(KEY_A).get().uri("/api/cards/" + card.id()).retrieve().body(CardView.class).sessions().stream()
			.map(s -> s.sessionId())
			.toList();
	}

	private static Map<String, Object> event(String session, String type, String branch) {
		return Map.of("eventId", UUID.randomUUID().toString(), "event", type, "agent", "claude-code", "sessionId",
				session, "occurredAt", Instant.now().toString(), "branch", branch);
	}

	private RestClient client(String key) {
		return RestClient.builder().baseUrl("http://localhost:" + port)
			.defaultHeaders(headers -> headers.setBearerAuth(key)).build();
	}

	private String integrationKey(String teamKey, String team) {
		return client(teamKey).post().uri("/api/teams/" + team + "/integration-key").retrieve()
			.body(TeamInfo.IntegrationKey.class).key();
	}

	private CardView connect(String key, String team, long repositoryId) {
		return client(key).post().uri("/api/teams/" + team + "/github/issues")
			.body(Map.of("number", 165, "id", repositoryId + 1, "repositoryId", repositoryId))
			.retrieve().body(CardView.class);
	}

	private static Map<String, Object> review(String branch) {
		Map<String, Object> m = new HashMap<>();
		m.put("prNumber", 5);
		m.put("prUrl", "https://github.com/team-a/app/pull/5");
		m.put("branch", branch);
		m.put("reviewId", (long) UUID.randomUUID().hashCode() & 0xffffffL);
		m.put("author", "reviewer");
		m.put("authorType", "User");
		m.put("state", "commented");
		m.put("body", "확인했어요");
		m.put("submittedAt", Instant.now().toString());
		return m;
	}

	private static String issue(String repo, long id) {
		return issue(repo, id, 165, "open", "2026-10-01T00:00:00Z");
	}

	private static String issue(String repo, long id, int number, String state, String updatedAt) {
		return """
			{"id":%d,"number":%d,"title":"이슈 %d","state":"%s",
			 "repository_url":"https://api.github.com/repos/%s",
			 "updated_at":"%s","assignees":[]}
			""".formatted(id, number, number, state, repo, updatedAt);
	}

	@Test
	void branchesAreGroupedByIssueNumberWithTheTeamBranchPattern() {
		Map<String, Object> a = client(KEY_A).get().uri("/api/teams/" + TEAM_A + "/github/branches").retrieve()
			.body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {
			});
		assertThat(a).containsOnlyKeys("165", "292");
		assertThat(a.get("165")).isEqualTo(java.util.List.of("feat/playlist-165-create-api"));
		assertThat(a.get("292")).isEqualTo(java.util.List.of("chore/292-kit"));
		// 브랜치 규칙이 없는 팀은 빈 값(웹이 예시 이름을 보여 준다).
		assertThat(client(KEY_B).get().uri("/api/teams/" + TEAM_B + "/github/branches").retrieve().body(Map.class))
			.isEmpty();
	}

	private static HttpServer github() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", exchange -> {
				String auth = exchange.getRequestHeaders().getFirst("Authorization");
				String path = exchange.getRequestURI().getPath();
				String response = "";
				if ("Bearer token-a".equals(auth)) {
					response = switch (path) {
						case "/repos/team-a/app" -> "{\"id\":501,\"has_issues\":true}";
						case "/repos/team-a/app/issues/165" -> issue("team-a/app", 502);
						case "/repos/team-a/app/issues/170" -> issue170.get();
						case "/repos/team-a/app/issues/171" -> issue("team-a/app", 504, 171, "closed", "2026-10-01T00:00:00Z");
						case "/repos/team-a/app/branches" -> "[{\"name\":\"develop\"},{\"name\":\"feat/playlist-165-create-api\"},"
								+ "{\"name\":\"chore/292-kit\"},{\"name\":\"card-3-x\"}]";
						default -> "";
					};
				}
				else if ("Bearer token-b".equals(auth)) {
					response = switch (path) {
						case "/repos/team-b/app" -> "{\"id\":777,\"has_issues\":true}";
						case "/repos/team-b/app/issues/165" -> issue("team-b/app", 778);
						default -> "";
					};
				}
				byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(response.isEmpty() ? HttpStatus.FORBIDDEN.value() : 200, bytes.length);
				try (var output = exchange.getResponseBody()) {
					output.write(bytes);
				}
			});
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

}
