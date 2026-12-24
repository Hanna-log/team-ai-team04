package dev.teamai.home;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.teamai.board.CardStatus;
import dev.teamai.board.CardView;
import dev.teamai.board.WorkingNowView;
import dev.teamai.session.SessionViews;
import dev.teamai.team.MemberInfo;

import static org.assertj.core.api.Assertions.assertThat;

class HomeServicePeopleTest {

	private static final UUID TEAM_ID = UUID.randomUUID();

	private static final Instant T1 = Instant.parse("2026-12-24T07:00:00Z");

	private static final Instant T2 = Instant.parse("2026-12-24T07:30:00Z");

	@Test
	void resolvesCardsForAiSessionHumanWorkIdleReviewAndIgnoresTodoOrDone() {
		MemberInfo aiMember = member("승현");
		MemberInfo humanMember = member("상엽");
		MemberInfo idleReview = member("양현");
		MemberInfo bothStates = member("세중");
		MemberInfo todoDone = member("수영");
		MemberInfo recentCommitMember = member("현우");

		CardView aiExplicit = card(185, "회원가입 구현", CardStatus.IN_PROGRESS, aiMember, T1);
		CardView aiOther = card(186, "다른 진행 카드", CardStatus.IN_PROGRESS, aiMember, T2);
		CardView dmReview = card(132, "DM 대화방 구현", CardStatus.IN_REVIEW, humanMember, T2);
		CardView contentReview = card(169, "콘텐츠 모델 구현", CardStatus.IN_REVIEW, idleReview, T2);
		CardView sejungReview = card(140, "리뷰 중 카드", CardStatus.IN_REVIEW, bothStates, T2);
		CardView sejungProgress = card(124, "진행 중 카드", CardStatus.IN_PROGRESS, bothStates, T1);
		CardView todoCard = card(200, "할 일 카드", CardStatus.TODO, todoDone, T2);
		CardView doneCard = card(201, "완료 카드", CardStatus.DONE, todoDone, T2);
		CardView recentActive = card(210, "최근 커밋 카드", CardStatus.IN_REVIEW, null, T1);

		List<CardView> cards = List.of(aiExplicit, aiOther, dmReview, contentReview, sejungReview, sejungProgress,
				todoCard, doneCard, recentActive);
		Map<UUID, WorkingNowView.CardRef> refs = new HashMap<>();
		cards.forEach(c -> refs.put(c.id(), new WorkingNowView.CardRef(c.id(), c.number(), c.title())));

		WorkingNowView working = new WorkingNowView(
				List.of(
						new WorkingNowView.Entry(aiMember.id(), aiMember.name(), WorkingNowView.AI_SESSION,
								"claude-code", refs.get(aiExplicit.id()), List.of(), T2, null),
						new WorkingNowView.Entry(humanMember.id(), humanMember.name(), WorkingNowView.HUMAN_WORK, null,
								null, List.of(new WorkingNowView.FileItem("src/Dm.java", false, false)), T2, "git"),
						new WorkingNowView.Entry(recentCommitMember.id(), recentCommitMember.name(),
								WorkingNowView.HUMAN_WORK, null, null, List.of(), T2, "git")),
				List.of(), null);

		List<SessionViews.Item> recent = List.of(
				sessionItem(recentCommitMember, recentActive.id(), T2),
				sessionItem(todoDone, doneCard.id(), T2));

		List<HomeView.Person> people = HomeService.people(
				List.of(aiMember, humanMember, idleReview, bothStates, todoDone, recentCommitMember),
				working, recent, cards, refs);

		assertThat(byName(people, "승현").card().number()).isEqualTo(185);

		HomeView.Person sangyeop = byName(people, "상엽");
		assertThat(sangyeop.working()).isTrue();
		assertThat(sangyeop.card().number()).isEqualTo(132);

		HomeView.Person yanghyun = byName(people, "양현");
		assertThat(yanghyun.working()).isFalse();
		assertThat(yanghyun.card().number()).isEqualTo(169);

		assertThat(byName(people, "세중").card().number()).isEqualTo(124);
		assertThat(byName(people, "수영").card()).isNull();
		assertThat(byName(people, "현우").card().number()).isEqualTo(210);
	}

	private static HomeView.Person byName(List<HomeView.Person> people, String name) {
		return people.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
	}

	private static MemberInfo member(String name) {
		return new MemberInfo(UUID.randomUUID(), TEAM_ID, name, "claude-code", T1, "k", T1, null);
	}

	private static CardView card(int number, String title, CardStatus status, MemberInfo assignee, Instant updatedAt) {
		CardView.Assignee a = assignee == null ? null : new CardView.Assignee(assignee.id(), assignee.name(), "claude-code", null);
		return new CardView(UUID.randomUUID(), TEAM_ID, number, title, null, status, a, null, List.of(), List.of(),
				List.of(), List.of(), null, T1, updatedAt, null, null, null, null, null);
	}

	private static SessionViews.Item sessionItem(MemberInfo m, UUID cardId, Instant at) {
		return new SessionViews.Item(UUID.randomUUID(), "s-" + UUID.randomUUID(), m.id(), m.name(), "human", at, at,
				true, at, 0, 0, 0, 0, null, "msg", at, List.of(), null, cardId, 0L, null, null);
	}

}
