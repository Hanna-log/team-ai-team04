package dev.teamai.board;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import dev.teamai.common.ApiException;
import dev.teamai.team.Caller;

/**
 * 저장소 이슈와 계획판 카드를 정기적으로 맞춘다. GitHub Action은 이슈 하나가 바뀔 때마다 부르지만, 이슈 삭제는 알려 주지 않고 Action이 실패한
 * 변경은 빠진다. 그래서 서버가 열린 이슈 전체를 직접 읽어 빠진 것을 채운다.
 */
@Service
public class GitHubIssueSync {

	private static final Logger log = LoggerFactory.getLogger(GitHubIssueSync.class);

	private final GitHubIssues github;

	private final BoardService board;

	GitHubIssueSync(GitHubIssues github, BoardService board) {
		this.github = github;
		this.board = board;
	}

	@Scheduled(fixedDelayString = "${teamai.github.sync-delay-ms:300000}", initialDelayString = "${teamai.github.sync-initial-delay-ms:60000}")
	void syncAll() {
		github.linkedRepositories().forEach((teamId, repositoryId) -> {
			try {
				sync(teamId, repositoryId);
			}
			catch (RuntimeException e) {
				// GitHub에 잠깐 닿지 않아도 다음 차례에 다시 맞춘다.
				log.warn("GitHub 이슈를 맞추지 못했어요: team={} {}", teamId, e.getMessage());
			}
		});
	}

	/** 동기화 한 번의 결과. {@code added}는 새 카드, {@code updated}는 내용이나 상태가 바뀐 카드, {@code removed}는 삭제된 이슈의 카드 수. */
	public record Result(int added, int updated, int removed) {
	}

	/** 웹의 '지금 맞추기': 다음 차례를 기다리지 않고 바로 맞춘다. 팀 키와 그 팀의 개인 키로 쓴다. */
	public Result syncNow(Caller caller, UUID teamId) {
		caller.requireTeam(teamId);
		Long repositoryId = github.linkedRepositories().get(teamId);
		if (repositoryId == null) {
			throw ApiException.badRequest("이 팀에 연결된 GitHub 저장소가 없어요.");
		}
		return sync(teamId, repositoryId);
	}

	/** 열린 이슈는 카드를 만들거나 최신으로 맞추고, 목록에서 사라진 이슈는 하나씩 읽어 닫혔는지 삭제됐는지 확인한다. 마지막에 PR로 상태를 맞춘다. */
	public Result sync(UUID teamId, long repositoryId) {
		Caller caller = new Caller(Caller.Kind.TEAM, teamId, null, null);
		GitHubIssues.OpenWork work = github.openWork(caller, teamId, null);
		Map<Integer, GitHubIssue> known = board.knownOpenIssues(teamId, repositoryId);
		int added = 0;
		int updated = 0;
		int removed = 0;
		for (GitHubIssue issue : work.issues()) {
			if (issue.equals(known.get(issue.number()))) {
				continue;
			}
			try {
				board.syncGitHubIssue(caller, issue);
				if (known.containsKey(issue.number())) {
					updated++;
				}
				else {
					added++;
				}
			}
			catch (ApiException e) {
				log.warn("이슈 #{} 카드를 맞추지 못했어요: {}", issue.number(), e.getMessage());
			}
		}
		Set<Integer> listed = work.issues().stream().map(GitHubIssue::number).collect(Collectors.toSet());
		for (int number : known.keySet()) {
			if (listed.contains(number)) {
				continue;
			}
			try {
				board.syncGitHubIssue(caller, github.fetch(caller, teamId, number));
				updated++;
			}
			catch (ApiException e) {
				// 권한 문제나 일시 오류로 못 읽은 것과 구분하려고, GitHub가 삭제됐다고 답한 때(410)만 지운다.
				if (e.status() == HttpStatus.GONE) {
					board.removeDeletedIssue(teamId, repositoryId, number);
					removed++;
					log.info("삭제된 이슈 #{}의 카드를 정리했어요: team={}", number, teamId);
				}
				else {
					log.warn("이슈 #{} 카드를 맞추지 못했어요: {}", number, e.getMessage());
				}
			}
		}
		updated += board.applyPullRequests(teamId, repositoryId, work.pullRequests());
		return new Result(added, updated, removed);
	}

}
