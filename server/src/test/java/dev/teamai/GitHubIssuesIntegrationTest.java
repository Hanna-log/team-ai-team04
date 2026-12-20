package dev.teamai;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardStatus;
import dev.teamai.board.CardView;
import dev.teamai.board.GitHubIssueSync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql(statements = """
		insert into team (id, name, team_key_hash, created_at)
		values ('6a83656a-e58b-4033-b367-a9d8afcb0f37', 'GitHub fixture',
			'fe5f81bdf390ce1c596d8c55be45ff5622bf35470ce06402496ffd8387c9878e', now())
		on conflict do nothing;
		""")
class GitHubIssuesIntegrationTest {

	private static final String TEAM = "6a83656a-e58b-4033-b367-a9d8afcb0f37";
	private static final String KEY = "tai_t_abcdefghijklmnopqrstuvwxyz012345";
	private static final String ISSUE = """
		{"id":91,"number":12,"title":"GitHub 작업","state":"open",
		 "repository_url":"https://api.github.com/repos/example/project",
		 "updated_at":"2026-10-01T00:00:00Z","assignees":[{"login":"octocat"}]}
		""";
	private static final AtomicReference<String> current = new AtomicReference<>(ISSUE);
	private static final AtomicReference<String> lastListQuery = new AtomicReference<>();
	private static final AtomicReference<String> lastPatch = new AtomicReference<>();
	/** 있으면 열린 이슈 목록으로 이 번호들만 돌려준다. */
	private static final AtomicReference<List<Integer>> openNumbers = new AtomicReference<>();
	/** 열린 이슈 목록에 함께 들어갈 PR(JSON). */
	private static final AtomicReference<String> pullRequests = new AtomicReference<>("");
	private static final java.util.Set<Integer> goneNumbers = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private static final HttpServer github = github();

	@org.springframework.beans.factory.annotation.Autowired
	GitHubIssueSync sync;

	@LocalServerPort
	int port;

	@DynamicPropertySource
	static void settings(DynamicPropertyRegistry properties) {
		properties.add("teamai.github.team-id", () -> TEAM);
		properties.add("teamai.github.repository", () -> "example/project");
		properties.add("teamai.github.repository-id", () -> "501");
		properties.add("teamai.github.token", () -> "fixture-token");
		properties.add("teamai.github.sync-initial-delay-ms", () -> "86400000");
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
	void searchesLinksImportsRefreshesAndUnlinksThroughTheBoardApi() {
		RestClient http = RestClient.builder().baseUrl("http://localhost:" + port)
			.defaultHeaders(headers -> headers.setBearerAuth(KEY)).build();
		String team = "/api/teams/" + TEAM;
		String issues = team + "/github/issues";
		int before = http.get().uri(team + "/cards").retrieve().body(List.class).size();
		assertThat(http.get().uri(team + "/github").retrieve().body(Map.class))
			.containsEntry("newIssueUrl", "https://github.com/example/project/issues/new/choose");
		List<?> results = http.post().uri(issues + "/search").body(Map.of("query", "작업"))
			.retrieve().body(List.class);
		assertThat(http.post().uri(issues + "/search")
			.body(Map.of("query", "https://github.com/example/project/issues/12"))
			.retrieve().body(List.class)).hasSize(1);
		assertThat(results).hasSize(1);
		assertThatThrownBy(() -> http.post().uri(issues + "/search")
			.body(Map.of("query", "https://github.com/another/project/issues/12")).retrieve().body(List.class))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);

		CardView local = http.post().uri(team + "/cards").body(Map.of("title", "로컬 작업", "description", "작업 맥락"))
			.retrieve().body(CardView.class);
		String card = "/api/cards/" + local.id();
		CardView linked = connect(http, issues, 12, local.id());
		assertThat(linked.id()).isEqualTo(local.id());
		assertThat(linked.number()).isEqualTo(local.number());
		assertThat(linked.title()).isEqualTo("GitHub 작업");
		assertThat(linked.description()).isEqualTo("작업 맥락");
		assertThat(linked.githubIssue().assignees()).containsExactly("octocat");
		assertThat(connect(http, issues, 12, null).id()).isEqualTo(local.id());
		assertThatThrownBy(() -> http.patch().uri(card + "/status").body(Map.of("status", "DONE"))
			.retrieve().body(CardView.class)).isInstanceOf(HttpClientErrorException.Conflict.class);

		var one = CompletableFuture.supplyAsync(() -> connect(http, issues, 13, null));
		var two = CompletableFuture.supplyAsync(() -> connect(http, issues, 13, null));
		assertThat(one.join().id()).isEqualTo(two.join().id());
		assertThat(http.get().uri(team + "/cards").retrieve().body(List.class)).hasSize(before + 2);

		current.set("");
		assertThatThrownBy(() -> http.post().uri(card + "/github/refresh").retrieve().body(CardView.class))
			.isInstanceOf(HttpServerErrorException.BadGateway.class);
		current.set(ISSUE.replace("open", "closed").replace("10-01", "10-02"));
		CardView refreshed = http.post().uri(card + "/github/refresh").retrieve().body(CardView.class);
		assertThat(refreshed.status()).isEqualTo(CardStatus.DONE);
		assertThat(http.get().uri(team + "/cards/by-number/" + local.number() + "/pr-summary")
			.retrieve().body(String.class)).contains("로컬 작업").doesNotContain("GitHub 작업");

		CardView detached = http.delete().uri(card + "/github").retrieve().body(CardView.class);
		assertThat(detached.title()).isEqualTo("로컬 작업");
		assertThat(detached.status()).isEqualTo(local.status());
		assertThat(detached.description()).isEqualTo(local.description());
		assertThat(detached.githubIssue()).isNull();
	}

	@Test
	void importsOpenIssuesAtOnceSkippingExistingCardsAndPullRequests() {
		RestClient teamKey = RestClient.builder().baseUrl("http://localhost:" + port)
			.defaultHeaders(headers -> headers.setBearerAuth(KEY)).build();
		String team = "/api/teams/" + TEAM;
		int before = teamKey.get().uri(team + "/cards").retrieve().body(List.class).size();

		// 쪽 1(100개 꽉 참: 이슈 99 + PR 1) → 쪽 2(이슈 1)까지 읽는다.
		Map<String, Object> first = teamKey.post().uri(team + "/github/issues/import").body(Map.of("scope", "all"))
			.retrieve().body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(first).containsEntry("created", 100).containsEntry("existing", 0);
		assertThat(teamKey.get().uri(team + "/cards").retrieve().body(List.class)).hasSize(before + 100);

		// 다시 눌러도 카드가 겹치지 않는다.
		Map<String, Object> again = teamKey.post().uri(team + "/github/issues/import").body(Map.of("scope", "all"))
			.retrieve().body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(again).containsEntry("created", 0).containsEntry("existing", 100);

		// 팀 키는 "내 담당"을 쓸 수 없다(개인 키 전용).
		assertThatThrownBy(() -> teamKey.post().uri(team + "/github/issues/import").body(Map.of("scope", "mine"))
			.retrieve().body(Map.class)).isInstanceOf(HttpClientErrorException.BadRequest.class);
		assertThatThrownBy(() -> teamKey.post().uri(team + "/github/issues/import").body(Map.of("scope", "other"))
			.retrieve().body(Map.class)).isInstanceOf(HttpClientErrorException.BadRequest.class);

		// 개인 키: GitHub 아이디가 없으면 400, 넣으면 그 아이디를 담당자로 걸러 읽는다.
		Map<?, ?> member = teamKey.post().uri(team + "/members").body(Map.of("name", "김예준", "agent", "claude-code"))
			.retrieve().body(Map.class);
		String memberKey = (String) teamKey.post().uri(team + "/members/" + member.get("id") + "/keys")
			.retrieve().body(Map.class).get("key");
		RestClient mine = RestClient.builder().baseUrl("http://localhost:" + port)
			.defaultHeaders(headers -> headers.setBearerAuth(memberKey)).build();
		assertThatThrownBy(() -> mine.post().uri(team + "/github/issues/import").body(Map.of("scope", "mine"))
			.retrieve().body(Map.class)).isInstanceOf(HttpClientErrorException.BadRequest.class);
		assertThatThrownBy(() -> mine.put().uri("/api/me/models").body(Map.of("githubLogin", "bad login!"))
			.retrieve().body(Map.class)).isInstanceOf(HttpClientErrorException.BadRequest.class);
		assertThat(mine.put().uri("/api/me/models").body(Map.of("githubLogin", "@Octo-cat"))
			.retrieve().body(Map.class)).containsEntry("githubLogin", "Octo-cat");
		// 다른 설정만 바꿔도(빈 값) 아이디는 그대로다.
		assertThat(mine.put().uri("/api/me/models").body(Map.of("summaryFrequency", "reduced"))
			.retrieve().body(Map.class)).containsEntry("githubLogin", "Octo-cat");
		Map<String, Object> own = mine.post().uri(team + "/github/issues/import").body(Map.of("scope", "mine"))
			.retrieve().body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(own).containsEntry("created", 0).containsEntry("existing", 100);
		assertThat(lastListQuery.get()).contains("assignee=Octo-cat");

		// 골라서 가져오기: 고른 번호만(이미 카드가 있으면 건너뜀).
		Map<String, Object> picked = mine.post().uri(team + "/github/issues/import")
			.body(Map.of("scope", "selected", "numbers", List.of(1000, 1001)))
			.retrieve().body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(picked).containsEntry("created", 0).containsEntry("existing", 2);
		assertThatThrownBy(() -> mine.post().uri(team + "/github/issues/import").body(Map.of("scope", "selected"))
			.retrieve().body(Map.class)).isInstanceOf(HttpClientErrorException.BadRequest.class);

		// 검색어 없이 검색하면 열린 이슈 전부(PR 제외 100개).
		assertThat(mine.post().uri(team + "/github/issues/search").body(Map.of("query", ""))
			.retrieve().body(List.class)).hasSize(100);

		// 카드 담당자 지정: GitHub 이슈 담당자를 그 팀원의 GitHub 아이디로 바꾸고, 카드 담당자는 GitHub 담당자를 따라간다.
		List<CardView> board = List.of(mine.get().uri(team + "/cards").retrieve().body(CardView[].class));
		CardView target = board.stream().filter(c -> c.githubIssue() != null && c.githubIssue().number() == 1000)
			.findFirst().orElseThrow();
		CardView other = board.stream().filter(c -> c.githubIssue() != null && c.githubIssue().number() == 1001)
			.findFirst().orElseThrow();
		assertThat(target.assignee()).isNull();
		List<CardView> assigned = List.of(mine.post().uri(team + "/github/issues/assignees")
			.body(Map.of("cardIds", List.of(target.id(), other.id()), "memberId", member.get("id")))
			.retrieve().body(CardView[].class));
		assertThat(assigned).hasSize(2).allSatisfy(c -> {
			assertThat(c.githubIssue().assignees()).containsExactly("Octo-cat");
			assertThat(c.assignee().memberId().toString()).isEqualTo(member.get("id"));
		});
		assertThat(lastPatch.get()).contains("Octo-cat");
		// 비우면 담당자 없음.
		List<CardView> cleared = List.of(mine.post().uri(team + "/github/issues/assignees")
			.body(Map.of("cardIds", List.of(target.id()))).retrieve().body(CardView[].class));
		assertThat(cleared.getFirst().githubIssue().assignees()).isEmpty();
		assertThat(cleared.getFirst().assignee()).isNull();
		// GitHub 아이디가 없는 팀원은 지정할 수 없다.
		Map<?, ?> noLogin = teamKey.post().uri(team + "/members").body(Map.of("name", "박지민", "agent", "codex"))
			.retrieve().body(Map.class);
		assertThatThrownBy(() -> mine.post().uri(team + "/github/issues/assignees")
			.body(Map.of("cardIds", List.of(target.id()), "memberId", noLogin.get("id")))
			.retrieve().body(List.class)).isInstanceOf(HttpClientErrorException.BadRequest.class);

		// 공통: 모든 팀원의 GitHub 아이디가 있어야 하고, 지정하면 한 사람의 카드로 보이지 않는다.
		Map<String, Object> everyone = Map.of("cardIds", List.of(target.id()), "everyone", true);
		assertThatThrownBy(() -> mine.post().uri(team + "/github/issues/assignees").body(everyone)
			.retrieve().body(List.class)).isInstanceOf(HttpClientErrorException.BadRequest.class);
		for (Object m : teamKey.get().uri(team + "/members").retrieve().body(List.class)) {
			String id = (String) ((Map<?, ?>) m).get("id");
			if (!id.equals(member.get("id"))) {
				String key = (String) teamKey.post().uri(team + "/members/" + id + "/keys").retrieve().body(Map.class)
					.get("key");
				teamKey.put().uri("/api/me/models").headers(h -> h.setBearerAuth(key))
					.body(Map.of("githubLogin", "user-" + id.substring(0, 8))).retrieve().toBodilessEntity();
			}
		}
		CardView shared = mine.post().uri(team + "/github/issues/assignees").body(everyone)
			.retrieve().body(CardView[].class)[0];
		assertThat(shared.githubIssue().assignees()).hasSizeGreaterThan(1).contains("Octo-cat");
		assertThat(shared.assignee()).isNull();
	}

	private static String issue(int number, String state) {
		return ISSUE.replace("\"id\":91", "\"id\":" + (number + 5000)).replace("\"number\":12", "\"number\":" + number)
			.replace("\"open\"", "\"" + state + "\"");
	}

	@Test
	void periodicSyncAddsClosesAndRemovesCardsToMatchTheRepository() {
		RestClient http = RestClient.builder().baseUrl("http://localhost:" + port)
			.defaultHeaders(headers -> headers.setBearerAuth(KEY)).build();
		String team = "/api/teams/" + TEAM;
		Map<?, ?> member = http.post().uri(team + "/members").body(Map.of("name", "댓글팀원", "agent", "codex"))
			.retrieve().body(Map.class);
		String memberKey = (String) http.post().uri(team + "/members/" + member.get("id") + "/keys")
			.retrieve().body(Map.class).get("key");
		try {
			// 3001은 계속 열림, 3002는 나중에 닫힘, 3003·3004는 삭제(3004에는 댓글), 3005는 읽기 거부(403).
			openNumbers.set(List.of(3001, 3002, 3003, 3004, 3005));
			sync.sync(UUID.fromString(TEAM), 501);
			CardView commented = issueCard(http, 3004);
			http.post().uri("/api/cards/" + commented.id() + "/comments").headers(h -> h.setBearerAuth(memberKey))
				.body(Map.of("body", "남길 댓글")).retrieve().toBodilessEntity();

			openNumbers.set(List.of(3001, 3006));
			goneNumbers.addAll(List.of(3003, 3004));
			sync.sync(UUID.fromString(TEAM), 501);

			assertThat(issueCard(http, 3001).status()).isEqualTo(CardStatus.TODO);
			assertThat(issueCard(http, 3002).status()).isEqualTo(CardStatus.DONE);
			assertThat(issueCard(http, 3003)).isNull();
			assertThat(issueCard(http, 3004).status()).isEqualTo(CardStatus.DONE);
			assertThat(issueCard(http, 3005).status()).isEqualTo(CardStatus.TODO);
			assertThat(issueCard(http, 3006)).isNotNull();
		}
		finally {
			openNumbers.set(null);
			goneNumbers.clear();
		}
	}

	@Test
	void pullRequestsMoveIssueCardsToReviewAndBack() {
		RestClient http = RestClient.builder().baseUrl("http://localhost:" + port)
			.defaultHeaders(headers -> headers.setBearerAuth(KEY)).build();
		String url = "/api/teams/" + TEAM + "/github/issues/sync";
		try {
			openNumbers.set(List.of(3101, 3102, 3103));
			pullRequests.set("," + pullRequest(3201, false, "Closes #3101") + "," + pullRequest(3202, true, "close #3102"));
			Map<?, ?> result = http.post().uri(url).retrieve().body(Map.class);
			assertThat(result.get("added")).isEqualTo(3);
			assertThat(issueCard(http, 3101).status()).isEqualTo(CardStatus.IN_REVIEW);
			assertThat(issueCard(http, 3102).status()).isEqualTo(CardStatus.IN_PROGRESS);
			assertThat(issueCard(http, 3103).status()).isEqualTo(CardStatus.TODO);

			// PR이 머지되지 않고 닫히면 진행 중으로 돌아오고, Draft를 풀면 리뷰 중이 된다.
			pullRequests.set("," + pullRequest(3202, false, "close #3102"));
			http.post().uri(url).retrieve().body(Map.class);
			assertThat(issueCard(http, 3101).status()).isEqualTo(CardStatus.IN_PROGRESS);
			assertThat(issueCard(http, 3102).status()).isEqualTo(CardStatus.IN_REVIEW);
		}
		finally {
			openNumbers.set(null);
			pullRequests.set("");
		}
	}

	@Test
	void cancelledImportsStayHiddenUntilImportedAgainOrStarted() {
		RestClient http = RestClient.builder().baseUrl("http://localhost:" + port)
			.defaultHeaders(headers -> headers.setBearerAuth(KEY)).build();
		String url = "/api/teams/" + TEAM + "/github/issues";
		try {
			// 3303은 PR이 있어 이미 시작한 이슈다.
			openNumbers.set(List.of(3301, 3302, 3303));
			pullRequests.set("," + pullRequest(3304, true, "Closes #3303"));
			http.post().uri(url + "/sync").retrieve().toBodilessEntity();
			List<UUID> ids = java.util.stream.Stream.of(3301, 3302, 3303).map(n -> issueCard(http, n).id()).toList();

			assertThat(http.post().uri(url + "/cancel-import").body(Map.of("cardIds", ids)).retrieve().body(Map.class).get("hidden"))
				.isEqualTo(2);
			// 정기 동기화가 다시 만들지 않는다.
			assertThat(http.post().uri(url + "/sync").retrieve().body(Map.class).get("added")).isEqualTo(0);
			assertThat(issueCard(http, 3301)).isNull();
			assertThat(issueCard(http, 3302)).isNull();
			assertThat(issueCard(http, 3303)).isNotNull();

			// 다시 가져오면 같은 카드가 돌아오고, 작업이 시작된 이슈는 저절로 돌아온다.
			assertThat(http.post().uri(url + "/import").body(Map.of("scope", "selected", "numbers", List.of(3301)))
				.retrieve().body(Map.class).get("created")).isEqualTo(1);
			assertThat(issueCard(http, 3301).id()).isEqualTo(ids.getFirst());
			pullRequests.set("," + pullRequest(3305, false, "Closes #3302"));
			http.post().uri(url + "/sync").retrieve().toBodilessEntity();
			assertThat(issueCard(http, 3302).status()).isEqualTo(CardStatus.IN_REVIEW);
		}
		finally {
			openNumbers.set(null);
			pullRequests.set("");
		}
	}

	private static String pullRequest(int number, boolean draft, String body) {
		return issue(number, "open").replace("\"id\":", "\"pull_request\":{},\"draft\":" + draft + ",\"body\":\"" + body
				+ "\",\"id\":");
	}

	private static CardView issueCard(RestClient http, int number) {
		return java.util.Arrays.stream(http.get().uri("/api/teams/" + TEAM + "/cards").retrieve().body(CardView[].class))
			.filter(c -> c.githubIssue() != null && c.githubIssue().number() == number)
			.findFirst()
			.orElse(null);
	}

	/** 목록 쪽 응답. 1쪽은 이슈 99개(번호 1000~1098)와 PR 1개, 2쪽은 이슈 1개(번호 1099). */
	private static String listPage(String query) {
		boolean second = query != null && query.contains("page=2");
		StringBuilder out = new StringBuilder("[");
		int from = second ? 1099 : 1000;
		int to = second ? 1099 : 1098;
		for (int n = from; n <= to; n++) {
			if (out.length() > 1) {
				out.append(',');
			}
			out.append(ISSUE.replace("\"id\":91", "\"id\":" + (n + 5000)).replace("\"number\":12", "\"number\":" + n));
		}
		if (!second) {
			out.append(',').append(ISSUE.replace("\"id\":91", "\"pull_request\":{},\"id\":9999")
				.replace("\"number\":12", "\"number\":2000"));
		}
		return out.append(']').toString();
	}

	private CardView connect(RestClient http, String path, int number, UUID cardId) {
		Map<String, Object> body = new java.util.HashMap<>(Map.of("number", number, "id", number + 79,
				"repositoryId", 501));
		if (cardId != null) {
			body.put("cardId", cardId);
		}
		return http.post().uri(path).body(body).retrieve().body(CardView.class);
	}

	private static HttpServer github() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", exchange -> {
				String response = "";
				var patch = java.util.regex.Pattern.compile("/repos/example/project/issues/(\\d+)")
					.matcher(exchange.getRequestURI().getPath());
				if ("PATCH".equals(exchange.getRequestMethod()) && patch.matches()
						&& "Bearer fixture-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
					// 담당자 바꾸기: 보낸 담당자로 바뀐 이슈를 돌려준다.
					String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
					lastPatch.set(body);
					var logins = java.util.regex.Pattern.compile("\"([A-Za-z0-9-]+)\"").matcher(
							body.substring(body.indexOf('[') + 1, body.lastIndexOf(']'))).results()
						.map(m -> "{\"login\":\"" + m.group(1) + "\"}").collect(java.util.stream.Collectors.joining(","));
					int n = Integer.parseInt(patch.group(1));
					response = ISSUE.replace("\"id\":91", "\"id\":" + (n + 5000))
						.replace("\"number\":12", "\"number\":" + n)
						.replace("2026-10-01", "2026-11-01")
						.replace("[{\"login\":\"octocat\"}]", "[" + logins + "]");
				}
				else if ("GET".equals(exchange.getRequestMethod())
						&& "Bearer fixture-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
					response = switch (exchange.getRequestURI().getPath()) {
						case "/repos/example/project" -> "{\"id\":501,\"has_issues\":true}";
						case "/repos/example/project/issues/12" -> current.get();
						case "/repos/example/project/issues" -> {
							lastListQuery.set(exchange.getRequestURI().getQuery());
							yield openNumbers.get() != null ? openNumbers.get().stream().map(n -> issue(n, "open"))
								.collect(java.util.stream.Collectors.joining(",", "[", pullRequests.get() + "]")) : listPage(exchange.getRequestURI().getQuery());
						}
						case "/repos/example/project/issues/13" -> ISSUE.replace("\"id\":91", "\"id\":92")
							.replace("\"number\":12", "\"number\":13");
						case "/repos/example/project/issues/3002" -> issue(3002, "closed");
						case "/search/issues" -> "{\"items\":[" + ISSUE + "," + ISSUE.replace("\"id\":91",
								"\"pull_request\":{},\"id\":92") + "]}";
						default -> "";
					};
				}
				byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				boolean gone = patch.matches() && goneNumbers.contains(Integer.parseInt(patch.group(1)));
				exchange.sendResponseHeaders(gone ? HttpStatus.GONE.value()
						: response.isEmpty() ? HttpStatus.FORBIDDEN.value() : 200, bytes.length);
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
