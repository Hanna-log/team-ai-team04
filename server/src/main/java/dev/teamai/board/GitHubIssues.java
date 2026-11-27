package dev.teamai.board;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import dev.teamai.common.ApiException;
import dev.teamai.team.Caller;

@Service
public class GitHubIssues {

	private static final String WEB_URL = "https://github.com/";
	private static final String API_URL = "https://api.github.com";
	private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9-]{1,39}/[A-Za-z0-9_.-]{1,100}");
	private static final Pattern LOGIN = Pattern.compile("[A-Za-z0-9-]{1,39}(?:\\[bot\\])?");
	private static final Pattern QUERY = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");

	private final RestClient http;
	private final UUID team;
	private final long repositoryId;
	private final String repository;
	private final String token;

	GitHubIssues(@Qualifier("githubIssueHttp") RestClient http,
			@Value("${teamai.github.team-id:}") UUID team,
			@Value("${teamai.github.repository-id:0}") long repositoryId,
			@Value("${teamai.github.repository:}") String repository,
			@Value("${teamai.github.token:}") String token) {
		this.http = http;
		this.team = team;
		this.repositoryId = repositoryId;
		this.repository = repository;
		this.token = token;
	}

	public record Settings(String repository, String newIssueUrl, boolean ready) {
	}

	public Settings settings(Caller caller, UUID teamId) {
		Settings settings = configuredSettings(caller, teamId);
		if (settings.ready()) {
			verifyRepository();
		}
		return settings;
	}

	private Settings configuredSettings(Caller caller, UUID teamId) {
		caller.requireTeam(teamId);
		if (!teamId.equals(team) || repositoryId <= 0 || !REPOSITORY.matcher(repository).matches()
				|| repository.endsWith("/.") || repository.endsWith("/..")) {
			return new Settings(null, null, false);
		}
		boolean ready = !token.isBlank();
		return new Settings(repository, ready ? WEB_URL + repository + "/issues/new" : null, ready);
	}

	public List<GitHubIssue> search(Caller caller, UUID teamId, String input) {
		requireConfigured(caller, teamId);
		String query = input == null ? "" : input.strip();
		if (query.contains("://") || query.regionMatches(true, 0, "github.com", 0, "github.com".length())) {
			var url = Pattern.compile(Pattern.quote(WEB_URL + repository) + "/issues/([1-9][0-9]{0,9})",
					Pattern.CASE_INSENSITIVE).matcher(query);
			if (!url.matches()) {
				throw ApiException.badRequest("연결된 저장소의 GitHub 이슈 URL을 입력해 주세요.");
			}
			int number;
			try {
				number = Integer.parseInt(url.group(1));
			}
			catch (NumberFormatException e) {
				throw ApiException.badRequest("GitHub 이슈 번호가 올바르지 않습니다.");
			}
			GitHubIssue issue = fetch(caller, teamId, number);
			return issue.isOpen() ? List.of(issue) : List.of();
		}
		String terms = QUERY.matcher(query).results().map(match -> match.group()).collect(Collectors.joining(" "));
		String filter = "repo:" + repository + " is:issue is:open in:title " + terms;
		verifyRepository();
		JsonNode result = read("/search/issues?per_page=30&q={query}", false, filter);
		verifyRepository();
		JsonNode items = result.path("items");
		if (!items.isArray()) {
			throw unavailable("GitHub 검색 응답을 확인할 수 없습니다.");
		}
		return StreamSupport.stream(items.spliterator(), false)
			.filter(item -> !item.has("pull_request") && "open".equals(item.path("state").asString())
					&& belongsToRepository(item))
			.map(this::parseIssue)
			.toList();
	}

	public GitHubIssue fetch(Caller caller, UUID teamId, int number) {
		requireConfigured(caller, teamId);
		verifyRepository();
		JsonNode response = read(repoPath() + "/issues/{number}", true, number);
		verifyRepository();
		if (response.has("pull_request") || !belongsToRepository(response)
				|| response.path("number").asInt() != number) {
			throw ApiException.notFound("연결된 저장소에서 이슈를 찾을 수 없습니다.");
		}
		return parseIssue(response);
	}

	public GitHubIssue refresh(Caller caller, GitHubIssue current) {
		requireConfigured(caller, caller.teamId());
		if (current.repositoryId() != repositoryId) {
			throw ApiException.notFound("카드에 연결된 GitHub 저장소 설정을 확인해 주세요.");
		}
		return fetch(caller, caller.teamId(), current.number());
	}

	private void requireConfigured(Caller caller, UUID teamId) {
		if (!configuredSettings(caller, teamId).ready()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "팀의 GitHub 이슈 읽기 설정이 필요합니다.");
		}
	}

	private String repoPath() {
		return "/repos/" + repository;
	}

	private boolean belongsToRepository(JsonNode item) {
		return (API_URL + repoPath()).equalsIgnoreCase(item.path("repository_url").asString());
	}

	private void verifyRepository() {
		JsonNode actual = read(repoPath(), false);
		if (actual.path("id").asLong() != repositoryId || !actual.path("has_issues").asBoolean()) {
			throw unavailable("등록된 GitHub 저장소와 이슈 사용 설정을 확인해 주세요.");
		}
	}

	private GitHubIssue parseIssue(JsonNode item) {
		long id = item.path("id").asLong();
		int number = item.path("number").asInt();
		String title = item.path("title").asString();
		String state = item.path("state").asString();
		if (id <= 0 || number <= 0 || title.isBlank() || (!"open".equals(state) && !"closed".equals(state))) {
			throw unavailable("GitHub 이슈 응답을 확인할 수 없습니다.");
		}
		List<String> assignees = StreamSupport.stream(item.path("assignees").spliterator(), false)
			.map(user -> user.path("login").asString())
			.filter(login -> LOGIN.matcher(login).matches())
			.toList();
		try {
			return new GitHubIssue(repositoryId, id, number, title, state, assignees,
					WEB_URL + repository + "/issues/" + number, Instant.parse(item.path("updated_at").asString()));
		}
		catch (DateTimeParseException e) {
			throw unavailable("GitHub 이슈의 수정 시간을 확인할 수 없습니다.");
		}
	}

	private JsonNode read(String path, boolean issue, Object... variables) {
		try {
			JsonNode body = http.get().uri(path, variables)
				.headers(headers -> headers.setBearerAuth(token))
				.retrieve()
				.onStatus(status -> status.is3xxRedirection(), (request, response) -> {
					throw unavailable("GitHub 저장소 주소가 바뀌었습니다. 등록 설정을 확인해 주세요.");
				})
				.body(JsonNode.class);
			if (body == null || !body.isObject()) {
				throw unavailable("GitHub 응답을 확인할 수 없습니다.");
			}
			return body;
		}
		catch (RestClientResponseException e) {
			int status = e.getStatusCode().value();
			if (issue && status == 404) {
				throw ApiException.notFound("GitHub 이슈를 찾을 수 없거나 읽을 권한이 없습니다.");
			}
			if (status == 401 || status == 403 || status == 404) {
				throw unavailable("GitHub 접근이 거부되었습니다. 서버의 이슈 읽기 권한이나 요청 한도를 확인해 주세요.");
			}
			throw unavailable("GitHub에서 이슈 정보를 불러오지 못했습니다.");
		}
		catch (RestClientException e) {
			throw unavailable("GitHub에 연결하거나 응답을 읽지 못했습니다.");
		}
	}

	private static ApiException unavailable(String message) {
		return new ApiException(HttpStatus.BAD_GATEWAY, message);
	}

}
