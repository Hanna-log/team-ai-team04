package dev.teamai.board;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.teamai.board.internal.WorkCardRepository;
import dev.teamai.session.ActiveWork;
import dev.teamai.session.SessionService;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OverlapConfigExclusionTest {

	private static final UUID TEAM_ID = UUID.randomUUID();

	private static final Instant NOW = Instant.parse("2026-12-24T08:47:00Z");

	@Test
	void overlapTargetsIgnoresTeamAiAndGithubPathsButKeepsJavaSourceOverlaps() {
		WorkCardRepository cards = mock(WorkCardRepository.class);
		SessionService sessions = mock(SessionService.class);
		TeamService teams = mock(TeamService.class);

		MemberInfo alice = member("이승현");
		MemberInfo bob = member("신상엽");

		when(cards.findByTeamIdAndStatus(TEAM_ID, CardStatus.IN_PROGRESS)).thenReturn(List.of());
		when(sessions.changedFilesByCards(TEAM_ID, List.of())).thenReturn(Map.of());
		when(teams.activeMembers(TEAM_ID)).thenReturn(List.of(alice, bob));
		when(sessions.activeWork(TEAM_ID)).thenReturn(List.of(
				new ActiveWork(bob.id(), true, null, "human-bob", null,
						List.of(".teamai/README.md", ".teamai/hooks/lib.py", ".github/workflows/deploy.yml",
								"src/main/java/com/sprint/mopl/user/domain/User.java"),
						NOW, ActiveWork.GIT)));

		OverlapTargets targets = new OverlapTargets(cards, sessions, teams);

		// 공용 설정 파일(.teamai/, .github/)만 겹치면 알림 대상이 비어야 한다.
		assertThat(targets.find(TEAM_ID, alice.id(), null,
				List.of(".teamai/README.md", ".teamai/hooks/lib.py", ".github/workflows/deploy.yml"))).isEmpty();

		// 공용 설정 파일과 실제 .java 소스 파일이 섞여 있으면 .java 파일만 겹침 알림 대상으로 남는다.
		List<OverlapTargets.Target> mixed = targets.find(TEAM_ID, alice.id(), null,
				List.of(".teamai/hooks/lib.py", ".github/workflows/deploy.yml",
						"src/main/java/com/sprint/mopl/user/domain/User.java"));
		assertThat(mixed).hasSize(1);
		assertThat(mixed.getFirst().memberId()).isEqualTo(bob.id());
		assertThat(mixed.getFirst().files()).containsExactly("src/main/java/com/sprint/mopl/user/domain/User.java");
	}

	@Test
	void workingNowAssemblerDoesNotFlagTeamAiOrGithubAsOverlap() {
		MemberInfo alice = member("이승현");
		MemberInfo bob = member("신상엽");
		Map<UUID, MemberInfo> members = Map.of(alice.id(), alice, bob.id(), bob);

		List<ActiveWork> active = List.of(
				new ActiveWork(alice.id(), false, "claude-code", "s-1", null,
						List.of(".teamai/hooks/lib.py", ".github/workflows/deploy.yml",
								"src/main/java/com/sprint/mopl/user/domain/User.java"),
						NOW, null),
				new ActiveWork(bob.id(), true, null, "human-bob", null,
						List.of(".teamai/hooks/lib.py", ".github/workflows/deploy.yml",
								"src/main/java/com/sprint/mopl/user/domain/User.java"),
						NOW, ActiveWork.GIT));

		WorkingNowView view = WorkingNowAssembler.assemble(members, active, Map.of(), List.of(), null);

		Map<String, Boolean> overlapByPath = view.files().stream()
			.collect(java.util.stream.Collectors.toMap(WorkingNowView.FileRow::path, WorkingNowView.FileRow::overlap));
		assertThat(overlapByPath.get(".teamai/hooks/lib.py")).isFalse();
		assertThat(overlapByPath.get(".github/workflows/deploy.yml")).isFalse();
		assertThat(overlapByPath.get("src/main/java/com/sprint/mopl/user/domain/User.java")).isTrue();
	}

	private static MemberInfo member(String name) {
		return new MemberInfo(UUID.randomUUID(), TEAM_ID, name, "claude-code", NOW, "k", NOW, null);
	}

}
