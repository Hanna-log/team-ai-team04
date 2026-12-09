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
import dev.teamai.board.GitHubIssues;
import dev.teamai.common.ApiException;
import dev.teamai.team.TeamService;

@RestController
class GitHubIssueController {

	private final GitHubIssues github;
	private final BoardService board;
	private final TeamService teams;

	GitHubIssueController(GitHubIssues github, BoardService board, TeamService teams) {
		this.github = github;
		this.board = board;
		this.teams = teams;
	}

	record Search(@Size(max = 240) String query) {
	}

	record Connect(@Positive long repositoryId, @Positive long id, @Positive int number, UUID cardId) {
	}

	@GetMapping("/api/teams/{teamId}/github")
	GitHubIssues.Settings settings(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return github.settings(teams.resolve(auth), teamId);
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
