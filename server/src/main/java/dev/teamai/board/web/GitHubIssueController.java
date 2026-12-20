package dev.teamai.board.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.board.BoardService;
import dev.teamai.board.CardView;
import dev.teamai.board.GitHubIssue;
import dev.teamai.board.GitHubIssueSync;
import dev.teamai.board.GitHubIssues;
import dev.teamai.common.ApiException;
import dev.teamai.team.TeamService;

@RestController
class GitHubIssueController {

	private final GitHubIssues github;
	private final BoardService board;
	private final TeamService teams;

	private final GitHubIssueSync issueSync;

	GitHubIssueController(GitHubIssues github, BoardService board, TeamService teams, GitHubIssueSync issueSync) {
		this.github = github;
		this.board = board;
		this.teams = teams;
		this.issueSync = issueSync;
	}

	record Search(@Size(max = 240) String query) {
	}

	/**
	 * {@code mine}이면 내 GitHub 아이디가 담당자인 이슈만, {@code all}이면 열린 이슈 전부, {@code selected}면 {@code numbers}의
	 * 열린 이슈만.
	 */
	record Import(@jakarta.validation.constraints.Pattern(regexp = "mine|all|selected") String scope,
			@Size(max = 500) List<@Positive Integer> numbers) {
	}

	/** 카드 여러 장의 GitHub 담당자를 한 팀원으로, {@code everyone}이면 지금 팀원 모두(공통)로(둘 다 없으면 담당자 없음). */
	record Assign(@jakarta.validation.constraints.NotEmpty @Size(max = 100) List<UUID> cardIds, UUID memberId,
			Boolean everyone) {
	}

	record CancelImport(@jakarta.validation.constraints.NotEmpty @Size(max = 1000) List<UUID> cardIds) {
	}

	record Cancelled(int hidden) {
	}

	record Connect(@Positive long repositoryId, @Positive long id, @Positive int number, UUID cardId) {
	}

	@GetMapping("/api/teams/{teamId}/github")
	GitHubIssues.Settings settings(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return github.settings(teams.resolve(auth), teamId);
	}

	/** 이슈 번호별 실제 브랜치 이름(팀 브랜치 규칙으로 읽은 것). 읽을 수 없으면 빈 값. */
	@GetMapping("/api/teams/{teamId}/github/branches")
	java.util.Map<Integer, List<String>> branches(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return github.branchesByIssue(teams.resolve(auth).requireTeam(teamId), teamId);
	}

	@PostMapping("/api/teams/{teamId}/github/issues/search")
	List<GitHubIssue> search(@PathVariable UUID teamId, @Valid @RequestBody Search search,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return github.search(teams.resolve(auth), teamId, search.query());
	}

	@PostMapping("/api/teams/{teamId}/github/issues")
	CardView connect(@PathVariable UUID teamId, @Valid @RequestBody Connect input,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		var caller = teams.resolve(auth).requireTeam(teamId);
		if (input.cardId() != null) {
			board.requireGitHubCard(caller, input.cardId());
		}
		var issue = github.fetch(caller, teamId, input.number());
		if (issue.repositoryId() != input.repositoryId() || issue.id() != input.id()) {
			throw ApiException.notFound("검색 결과와 GitHub 이슈가 일치하지 않습니다. 다시 검색해 주세요.");
		}
		return board.connectGitHubIssue(caller, teamId, input.cardId(), issue);
	}

	/** 열린 GitHub 이슈를 한꺼번에 새 카드로 가져온다. 내 담당만 가져오려면 웹 내 설정에 GitHub 아이디가 있어야 한다(개인 키 전용). */
	@PostMapping("/api/teams/{teamId}/github/issues/import")
	BoardService.ImportResult importIssues(@PathVariable UUID teamId, @Valid @RequestBody Import input,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		var caller = teams.resolve(auth).requireTeam(teamId);
		String assignee = null;
		if ("selected".equals(input.scope())) {
			java.util.Set<Integer> wanted = new java.util.HashSet<>(input.numbers() == null ? List.of() : input.numbers());
			if (wanted.isEmpty()) {
				throw ApiException.badRequest("가져올 이슈를 골라 주세요.");
			}
			return board.importGitHubIssues(caller, teamId, github.listOpen(caller, teamId, null).stream()
				.filter(issue -> wanted.contains(issue.number())).toList());
		}
		if (!"all".equals(input.scope())) {
			if (!caller.isMember()) {
				throw ApiException.badRequest("내 담당 이슈는 개인 키로 들어왔을 때만 가져올 수 있어요.");
			}
			assignee = teams.ownModels(caller).githubLogin();
			if (assignee == null) {
				throw ApiException.badRequest("설정 → AI별 요약 모델 카드에서 내 GitHub 아이디를 먼저 넣어 주세요.");
			}
		}
		return board.importGitHubIssues(caller, teamId, github.listOpen(caller, teamId, assignee));
	}

	/** 가져온 이슈 중 아직 시작하지 않은 카드를 계획판에서 뺀다. GitHub 이슈는 그대로다. */
	@PostMapping("/api/teams/{teamId}/github/issues/cancel-import")
	Cancelled cancelImport(@PathVariable UUID teamId, @Valid @RequestBody CancelImport input,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return new Cancelled(board.cancelImport(teams.resolve(auth), teamId, input.cardIds()));
	}

	/**
	 * GitHub 이슈 카드 여러 장의 담당자를 한 번에 바꾼다. GitHub 이슈의 담당자를 그 팀원의 GitHub 아이디로 바꾸고(서버 토큰에 Issues
	 * 쓰기 권한 필요), 카드도 바뀐 이슈로 맞춘다. {@code memberId}가 없으면 담당자를 비운다.
	 */
	@PostMapping("/api/teams/{teamId}/github/issues/assignees")
	List<CardView> assign(@PathVariable UUID teamId, @Valid @RequestBody Assign input,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		var caller = teams.resolve(auth).requireTeam(teamId);
		List<String> logins = List.of();
		if (Boolean.TRUE.equals(input.everyone())) {
			var active = teams.activeMembers(teamId);
			var missing = active.stream().filter(m -> m.githubLogin() == null).map(m -> m.name()).toList();
			if (!missing.isEmpty()) {
				throw ApiException.badRequest("공통으로 지정하려면 모든 팀원의 GitHub 아이디가 필요해요. 없는 팀원: "
						+ String.join(", ", missing));
			}
			logins = active.stream().map(m -> m.githubLogin()).toList();
		}
		else if (input.memberId() != null) {
			var member = teams.activeMembers(teamId).stream().filter(m -> m.id().equals(input.memberId())).findFirst()
				.orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
			if (member.githubLogin() == null) {
				throw ApiException.badRequest(member.name() + " 님의 GitHub 아이디가 없어요. 설정에서 먼저 넣어 주세요.");
			}
			logins = List.of(member.githubLogin());
		}
		List<CardView> changed = new java.util.ArrayList<>();
		for (UUID cardId : new java.util.LinkedHashSet<>(input.cardIds())) {
			var current = board.requireGitHubCard(caller, cardId);
			if (current == null) {
				throw ApiException.badRequest("GitHub 이슈와 연결된 카드만 여기서 담당자를 바꿀 수 있어요.");
			}
			var updated = github.setAssignees(caller, teamId, current.number(), logins);
			changed.add(board.refreshGitHubIssue(caller, cardId, current, updated));
		}
		return changed;
	}

	/**
	 * 이슈 동기화(연동 키 전용). GitHub Action이 이슈 열림·수정·닫힘 때 부른다. 카드가 없으면 열린 이슈로 새 카드를 만들고, 있으면 최신
	 * 상태(제목·담당자·닫힘)로 맞춘다. 카드가 없는 닫힌 이슈는 204.
	 */
	@PostMapping("/v1/github/issues/{number}/sync")
	ResponseEntity<CardView> sync(@PathVariable @Positive int number,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		var caller = teams.resolveIntegration(auth).requireIntegrationKey();
		var issue = github.fetch(caller, caller.teamId(), number);
		return board.syncGitHubIssue(caller, issue).map(ResponseEntity::ok)
			.orElseGet(() -> ResponseEntity.noContent().build());
	}

	/** 저장소 이슈·PR과 계획판을 지금 바로 맞춘다(평소에는 서버가 5분마다 맞춘다). */
	@PostMapping("/api/teams/{teamId}/github/issues/sync")
	GitHubIssueSync.Result syncNow(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return issueSync.syncNow(teams.resolve(auth), teamId);
	}

	@PostMapping("/api/cards/{cardId}/github/refresh")
	CardView refresh(@PathVariable UUID cardId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		var caller = teams.resolve(auth);
		var current = board.requireGitHubCard(caller, cardId);
		if (current == null) {
			throw ApiException.notFound("카드에 연결된 GitHub 이슈가 없습니다.");
		}
		return board.refreshGitHubIssue(caller, cardId, current, github.refresh(caller, current));
	}

	@DeleteMapping("/api/cards/{cardId}/github")
	CardView disconnect(@PathVariable UUID cardId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.disconnectGitHubIssue(teams.resolve(auth), cardId);
	}

}
