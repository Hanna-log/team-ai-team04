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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql(statements = """
		insert into team (id, name, team_key_hash, created_at)
		values ('6a83656a-e58b-4033-b367-a9d8afcb0f37', 'GitHub fixture',
			'fe5f81bdf390ce1c596d8c55be45ff5622bf35470ce06402496ffd8387c9878e', now());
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
	private static final HttpServer github = github();

	@LocalServerPort
	int port;

	@DynamicPropertySource
	static void settings(DynamicPropertyRegistry properties) {
		properties.add("teamai.github.team-id", () -> TEAM);
		properties.add("teamai.github.repository", () -> "example/project");
		properties.add("teamai.github.repository-id", () -> "501");
		properties.add("teamai.github.token", () -> "fixture-token");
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
		assertThat(http.get().uri(team + "/github").retrieve().body(Map.class))
			.containsEntry("newIssueUrl", "https://github.com/example/project/issues/new");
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
		assertThat(http.get().uri(team + "/cards").retrieve().body(List.class)).hasSize(2);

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
				if ("GET".equals(exchange.getRequestMethod())
						&& "Bearer fixture-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
					response = switch (exchange.getRequestURI().getPath()) {
						case "/repos/example/project" -> "{\"id\":501,\"has_issues\":true}";
						case "/repos/example/project/issues/12" -> current.get();
						case "/repos/example/project/issues/13" -> ISSUE.replace("\"id\":91", "\"id\":92")
							.replace("\"number\":12", "\"number\":13");
						case "/search/issues" -> "{\"items\":[" + ISSUE + "," + ISSUE.replace("\"id\":91",
								"\"pull_request\":{},\"id\":92") + "]}";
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
