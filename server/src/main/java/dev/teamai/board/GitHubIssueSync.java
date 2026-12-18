package dev.teamai.board;

import java.util.List;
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

	/** 열린 이슈는 카드를 만들거나 최신으로 맞추고, 목록에서 사라진 이슈는 하나씩 읽어 닫혔는지 삭제됐는지 확인한다. */
	public void sync(UUID teamId, long repositoryId) {
		Caller caller = new Caller(Caller.Kind.TEAM, teamId, null, null);
		List<GitHubIssue> open = github.listOpen(caller, teamId, null);
		Map<Integer, GitHubIssue> known = board.knownOpenIssues(teamId, repositoryId);
		for (GitHubIssue issue : open) {
			if (issue.equals(known.get(issue.number()))) {
				continue;
			}
			try {
				board.syncGitHubIssue(caller, issue);
			}
			catch (ApiException e) {
				log.warn("이슈 #{} 카드를 맞추지 못했어요: {}", issue.number(), e.getMessage());
			}
		}
		Set<Integer> listed = open.stream().map(GitHubIssue::number).collect(Collectors.toSet());
		for (int number : known.keySet()) {
			if (listed.contains(number)) {
				continue;
			}
			try {
				board.syncGitHubIssue(caller, github.fetch(caller, teamId, number));
			}
			catch (ApiException e) {
				// 권한 문제나 일시 오류로 못 읽은 것과 구분하려고, GitHub가 삭제됐다고 답한 때(410)만 지운다.
				if (e.status() == HttpStatus.GONE) {
					board.removeDeletedIssue(teamId, repositoryId, number);
					log.info("삭제된 이슈 #{}의 카드를 정리했어요: team={}", number, teamId);
				}
				else {
					log.warn("이슈 #{} 카드를 맞추지 못했어요: {}", number, e.getMessage());
				}
			}
		}
	}

}
