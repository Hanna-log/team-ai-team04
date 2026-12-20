package dev.teamai.board;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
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

	/** 한꺼번에 가져오기에서 읽는 최대 쪽 수(쪽당 100개, 최대 500개). */
	private static final int MAX_IMPORT_PAGES = 5;

	private static final int PAGE_SIZE = 100;

	private final RestClient http;
	private final Map<UUID, Link> links;

	GitHubIssues(@Qualifier("githubIssueHttp") RestClient http,
			@Value("${teamai.github.team-id:}") UUID team,
			@Value("${teamai.github.repository-id:0}") long repositoryId,
			@Value("${teamai.github.repository:}") String repository,
			@Value("${teamai.github.token:}") String token,
			@Value("${teamai.github.teams:}") String teams) {
		this.http = http;
		this.links = links(team, repositoryId, repository, token, teams);
	}

	/** 팀 하나의 GitHub 저장소 설정. {@code branch}는 브랜치 이름에서 이슈 번호(첫 번째 그룹)를 읽는 정규식이고 없으면 null. */
	record Link(UUID team, long repositoryId, String repository, String token, Pattern branch) {
	}

	/** 브랜치 이름에서 읽은 이슈. */
	public record IssueRef(long repositoryId, int number) {
	}

	static Map<UUID, Link> links(UUID team, long repositoryId, String repository, String token, String teams) {
		Map<UUID, Link> links = new HashMap<>();
		if (team != null) {
			links.put(team, new Link(team, repositoryId, repository, token, null));
		}
		int line = 0;
		for (String raw : (teams == null ? "" : teams).split("[;\\n]")) {
			line++;
			String entry = raw.strip();
			if (entry.isEmpty()) {
				continue;
			}
			String[] f = entry.split(",", 5);
			if (f.length < 4) {
				throw new IllegalStateException("TEAMAI_GITHUB_TEAMS " + line + "번째 항목 형식이 잘못됐습니다.");
			}
			Link link;
			try {
				UUID id = UUID.fromString(f[0].strip());
				Pattern branch = f.length == 5 && !f[4].isBlank() ? Pattern.compile(f[4].strip()) : null;
				if (branch != null && branch.matcher("").groupCount() < 1) {
					throw new IllegalArgumentException("group");
				}
				link = new Link(id, Long.parseLong(f[2].strip()), f[1].strip(), f[3].strip(), branch);
			}
			catch (IllegalArgumentException e) {
				throw new IllegalStateException("TEAMAI_GITHUB_TEAMS " + line + "번째 항목 값이 잘못됐습니다.");
			}
			if (links.putIfAbsent(link.team(), link) != null) {
				throw new IllegalStateException("TEAMAI_GITHUB_TEAMS에 같은 팀이 두 번 있습니다: " + link.team());
			}
		}
		return Map.copyOf(links);
	}

	/** 팀 정규식으로 브랜치 이름에서 이슈 번호를 읽는다. 정규식이 없거나 맞지 않으면 빈 값. */
	public Optional<IssueRef> issueOfBranch(UUID teamId, String branch) {
		Link link = links.get(teamId);
		if (link == null || link.branch() == null || branch == null) {
			return Optional.empty();
		}
		Matcher m = link.branch().matcher(branch);
		if (!m.find() || m.group(1) == null) {
			return Optional.empty();
		}
		try {
			int number = Integer.parseInt(m.group(1));
			return number > 0 ? Optional.of(new IssueRef(link.repositoryId(), number)) : Optional.empty();
		}
		catch (NumberFormatException e) {
			return Optional.empty();
		}
	}

	public record Settings(String repository, String newIssueUrl, boolean ready) {
	}

	public Settings settings(Caller caller, UUID teamId) {
		Settings settings = configuredSettings(caller, teamId);
		if (settings.ready()) {
			verifyRepository(links.get(teamId));
		}
		return settings;
	}

	/** 새 이슈 주소는 빈 이슈가 아니라 저장소의 이슈 템플릿을 고르는 화면이다. */
	private Settings configuredSettings(Caller caller, UUID teamId) {
		caller.requireTeam(teamId);
		Link link = links.get(teamId);
		if (link == null || link.repositoryId() <= 0 || link.repository() == null
				|| !REPOSITORY.matcher(link.repository()).matches() || link.repository().endsWith("/.")
				|| link.repository().endsWith("/..")) {
			return new Settings(null, null, false);
		}
		boolean ready = link.token() != null && !link.token().isBlank();
		return new Settings(link.repository(), ready ? WEB_URL + link.repository() + "/issues/new/choose" : null, ready);
	}

	public List<GitHubIssue> search(Caller caller, UUID teamId, String input) {
		Link link = requireConfigured(caller, teamId);
		String query = input == null ? "" : input.strip();
		if (query.contains("://") || query.regionMatches(true, 0, "github.com", 0, "github.com".length())) {
			var url = Pattern.compile(Pattern.quote(WEB_URL + link.repository()) + "/issues/([1-9][0-9]{0,9})",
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
		if (query.isEmpty()) {
			// 검색어 없이 검색하면 열린 이슈 전부(검색 API의 30개 제한 없이)를 돌려준다. 웹이 10개씩 쪽으로 나눠 보여 준다.
			return listOpen(caller, teamId, null);
		}
		String terms = QUERY.matcher(query).results().map(match -> match.group()).collect(Collectors.joining(" "));
		String filter = "repo:" + link.repository() + " is:issue is:open in:title " + terms;
		verifyRepository(link);
		JsonNode result = read(link, "/search/issues?per_page=30&q={query}", false, filter);
		verifyRepository(link);
		JsonNode items = result.path("items");
		if (!items.isArray()) {
			throw unavailable("GitHub 검색 응답을 확인할 수 없습니다.");
		}
		return StreamSupport.stream(items.spliterator(), false)
			.filter(item -> !item.has("pull_request") && "open".equals(item.path("state").asString())
					&& belongsToRepository(link, item))
			.map(item -> parseIssue(link, item))
			.toList();
	}

	/**
	 * 저장소의 열린 이슈(PR 제외)를 모두 읽는다. {@code assignee}(GitHub 아이디)가 있으면 그 사람이 담당자인 이슈만 읽는다. 계획판의
	 * "내 담당 이슈 모두 가져오기"·"열린 이슈 모두 가져오기"가 쓴다. 최대 {@value #MAX_IMPORT_PAGES}쪽까지만 읽는다.
	 */
	public List<GitHubIssue> listOpen(Caller caller, UUID teamId, String assignee) {
		return openWork(caller, teamId, assignee).issues();
	}

	/**
	 * 열린 이슈와, 열린 PR이 닫겠다고 적은 이슈. {@code pullRequests}는 이슈 번호 → 리뷰를 받을 준비가 됐는지(Draft면 거짓)이고, 한 이슈를 여러
	 * PR이 가리키면 하나라도 준비됐을 때 참이다.
	 */
	record OpenWork(List<GitHubIssue> issues, Map<Integer, Boolean> pullRequests) {
	}

	/** PR 본문의 이슈 닫기 표기(Closes #12, fix #12 등). GitHub가 이슈를 닫을 때 쓰는 낱말과 같다. */
	private static final Pattern CLOSES = Pattern.compile("\\b(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?):?\\s+#([1-9]\\d{0,8})\\b",
			Pattern.CASE_INSENSITIVE);

	/**
	 * 열린 이슈와 PR을 한 번에 읽는다. GitHub의 이슈 목록에는 PR도 본문·Draft 여부와 함께 들어 있어, PR 읽기 권한 없이 이슈 읽기 권한만으로 된다.
	 */
	OpenWork openWork(Caller caller, UUID teamId, String assignee) {
		Link link = requireConfigured(caller, teamId);
		verifyRepository(link);
		List<GitHubIssue> found = new java.util.ArrayList<>();
		Map<Integer, Boolean> pullRequests = new HashMap<>();
		String path = repoPath(link) + "/issues?state=open&per_page=" + PAGE_SIZE + "&page={page}";
		for (int page = 1; page <= MAX_IMPORT_PAGES; page++) {
			JsonNode items = assignee == null ? readNode(link, path, false, true, page)
					: readNode(link, path + "&assignee={assignee}", false, true, page, assignee);
			for (JsonNode item : items) {
				if (!"open".equals(item.path("state").asString()) || !belongsToRepository(link, item)) {
					continue;
				}
				if (item.has("pull_request")) {
					boolean ready = !item.path("draft").asBoolean();
					CLOSES.matcher(item.path("body").asString(""))
						.results()
						.forEach(m -> pullRequests.merge(Integer.valueOf(m.group(1)), ready, Boolean::logicalOr));
				}
				else {
					found.add(parseIssue(link, item));
				}
			}
			if (items.size() < PAGE_SIZE) {
				break;
			}
		}
		verifyRepository(link);
		return new OpenWork(found, pullRequests);
	}

	/** GitHub 저장소가 등록된 팀과 저장소 번호(정기 동기화가 돈다). */
	Map<UUID, Long> linkedRepositories() {
		return links.values().stream()
			.filter(l -> l.repositoryId() > 0 && l.token() != null && !l.token().isBlank())
			.collect(Collectors.toMap(Link::team, Link::repositoryId));
	}

	/** 브랜치 목록을 다시 읽기 전까지 쓰는 시간. 계획판을 열 때마다 GitHub를 부르지 않게 한다. */
	private static final java.time.Duration BRANCH_CACHE = java.time.Duration.ofMinutes(1);

	/** 브랜치 목록에서 읽는 최대 쪽 수(쪽당 100개). */
	private static final int MAX_BRANCH_PAGES = 10;

	private record CachedBranches(Instant at, Map<Integer, List<String>> byIssue) {
	}

	private final Map<UUID, CachedBranches> branchCache = new java.util.concurrent.ConcurrentHashMap<>();

	/**
	 * 저장소 브랜치 중 팀 브랜치 규칙으로 이슈 번호를 읽을 수 있는 것을 이슈 번호별로 모은다. 계획판의 "브랜치 이름 복사"가 이슈를 열 때
	 * 저장소가 자동으로 만든 실제 브랜치 이름(예: feat/playlist-165-create-api)을 보여 주는 데 쓴다. 서버 토큰에 Contents 읽기 권한이
	 * 없거나 팀 브랜치 규칙이 없으면 빈 값(웹이 예시 이름을 대신 보여 준다).
	 */
	public Map<Integer, List<String>> branchesByIssue(Caller caller, UUID teamId) {
		Link link = requireConfigured(caller, teamId);
		if (link.branch() == null) {
			return Map.of();
		}
		CachedBranches cached = branchCache.get(teamId);
		Instant now = Instant.now();
		if (cached != null && cached.at().plus(BRANCH_CACHE).isAfter(now)) {
			return cached.byIssue();
		}
		Map<Integer, List<String>> byIssue = new java.util.TreeMap<>();
		try {
			for (int page = 1; page <= MAX_BRANCH_PAGES; page++) {
				JsonNode items = readNode(link, repoPath(link) + "/branches?per_page=" + PAGE_SIZE + "&page={page}", false,
						true, page);
				for (JsonNode item : items) {
					String name = item.path("name").asString();
					issueOfBranch(teamId, name).ifPresent(ref -> byIssue
						.computeIfAbsent(ref.number(), k -> new java.util.ArrayList<>()).add(name));
				}
				if (items.size() < PAGE_SIZE) {
					break;
				}
			}
		}
		catch (ApiException e) {
			// 브랜치 이름은 있으면 좋은 정보라, 읽지 못해도 계획판은 그대로 쓰게 빈 값으로 둔다.
			return Map.of();
		}
		Map<Integer, List<String>> result = Map.copyOf(byIssue);
		branchCache.put(teamId, new CachedBranches(now, result));
		return result;
	}

	/**
	 * GitHub 이슈의 담당자를 {@code logins}로 바꾼다(빈 목록이면 담당자 없음). 서버 토큰에 Issues 쓰기 권한이 있어야 한다. 바뀐 이슈를
	 * 돌려준다.
	 */
	public GitHubIssue setAssignees(Caller caller, UUID teamId, int number, List<String> logins) {
		Link link = requireConfigured(caller, teamId);
		verifyRepository(link);
		JsonNode response;
		try {
			response = http.patch().uri(repoPath(link) + "/issues/{number}", number)
				.headers(headers -> headers.setBearerAuth(link.token()))
				.body(Map.of("assignees", logins))
				.retrieve()
				.body(JsonNode.class);
		}
		catch (RestClientResponseException e) {
			int status = e.getStatusCode().value();
			if (status == 401 || status == 403 || status == 404) {
				throw unavailable("GitHub 담당자를 바꾸지 못했습니다. 서버 토큰에 Issues 쓰기(Read and write) 권한이 있는지 확인해 주세요.");
			}
			if (status == 422) {
				throw ApiException.badRequest("GitHub가 담당자를 받지 않았습니다. 그 GitHub 아이디가 저장소에 접근할 수 있는지 확인해 주세요.");
			}
			throw unavailable("GitHub 담당자를 바꾸지 못했습니다.");
		}
		catch (RestClientException e) {
			throw unavailable("GitHub에 연결하거나 응답을 읽지 못했습니다.");
		}
		if (response == null || !response.isObject() || response.has("pull_request")
				|| !belongsToRepository(link, response) || response.path("number").asInt() != number) {
			throw unavailable("GitHub 이슈 응답을 확인할 수 없습니다.");
		}
		return parseIssue(link, response);
	}

	public GitHubIssue fetch(Caller caller, UUID teamId, int number) {
		Link link = requireConfigured(caller, teamId);
		verifyRepository(link);
		JsonNode response = read(link, repoPath(link) + "/issues/{number}", true, number);
		verifyRepository(link);
		if (response.has("pull_request") || !belongsToRepository(link, response)
				|| response.path("number").asInt() != number) {
			throw ApiException.notFound("연결된 저장소에서 이슈를 찾을 수 없습니다.");
		}
		return parseIssue(link, response);
	}

	public GitHubIssue refresh(Caller caller, GitHubIssue current) {
		Link link = requireConfigured(caller, caller.teamId());
		if (current.repositoryId() != link.repositoryId()) {
			throw ApiException.notFound("카드에 연결된 GitHub 저장소 설정을 확인해 주세요.");
		}
		return fetch(caller, caller.teamId(), current.number());
	}

	private Link requireConfigured(Caller caller, UUID teamId) {
		if (!configuredSettings(caller, teamId).ready()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "팀의 GitHub 이슈 읽기 설정이 필요합니다.");
		}
		return links.get(teamId);
	}

	private static String repoPath(Link link) {
		return "/repos/" + link.repository();
	}

	private static boolean belongsToRepository(Link link, JsonNode item) {
		return (API_URL + repoPath(link)).equalsIgnoreCase(item.path("repository_url").asString());
	}

	private void verifyRepository(Link link) {
		JsonNode actual = read(link, repoPath(link), false);
		if (actual.path("id").asLong() != link.repositoryId() || !actual.path("has_issues").asBoolean()) {
			throw unavailable("등록된 GitHub 저장소와 이슈 사용 설정을 확인해 주세요.");
		}
	}

	private GitHubIssue parseIssue(Link link, JsonNode item) {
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
			return new GitHubIssue(link.repositoryId(), id, number, title, state, assignees,
					WEB_URL + link.repository() + "/issues/" + number, Instant.parse(item.path("updated_at").asString()));
		}
		catch (DateTimeParseException e) {
			throw unavailable("GitHub 이슈의 수정 시간을 확인할 수 없습니다.");
		}
	}

	private JsonNode read(Link link, String path, boolean issue, Object... variables) {
		return readNode(link, path, issue, false, variables);
	}

	/** GitHub API를 읽는다. {@code array}면 목록 응답(배열)을, 아니면 객체 응답을 기대한다. */
	private JsonNode readNode(Link link, String path, boolean issue, boolean array, Object... variables) {
		try {
			JsonNode body = http.get().uri(path, variables)
				.headers(headers -> headers.setBearerAuth(link.token()))
				.retrieve()
				.onStatus(status -> status.is3xxRedirection(), (request, response) -> {
					throw unavailable("GitHub 저장소 주소가 바뀌었습니다. 등록 설정을 확인해 주세요.");
				})
				.body(JsonNode.class);
			if (body == null || (array ? !body.isArray() : !body.isObject())) {
				throw unavailable("GitHub 응답을 확인할 수 없습니다.");
			}
			return body;
		}
		catch (RestClientResponseException e) {
			int status = e.getStatusCode().value();
			if (issue && status == 410) {
				throw new ApiException(HttpStatus.GONE, "GitHub에서 삭제된 이슈입니다.");
			}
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
