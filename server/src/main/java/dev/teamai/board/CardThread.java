package dev.teamai.board;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 카드 대화: 이미 있는 기록(연결 세션·직접 작업 커밋·겹침·검사 결과·카드 활동)과 팀원 댓글을 시간순(오래된 것 먼저)으로 섞은 목록.
 * 댓글만 따로 저장되고 나머지는 조회할 때 모은다.
 */
public record CardThread(UUID cardId, int cardNumber, List<Item> items) {

	public static final String SESSION = "SESSION";

	public static final String COMMIT = "COMMIT";

	public static final String OVERLAP = "OVERLAP";

	public static final String ARCH_CHECK = "ARCH_CHECK";

	public static final String ASSIGNEE_CHANGED = "ASSIGNEE_CHANGED";

	public static final String STATUS_CHANGED = "STATUS_CHANGED";

	public static final String OVERLAP_CONTINUED = "OVERLAP_CONTINUED";

	public static final String COMMENT = "COMMENT";

	public static final String REVIEW = "REVIEW";

	/**
	 * 대화 한 줄. {@code kind}에 맞는 칸 하나만 채운다.
	 * @param memberName 그 일을 한 팀원(세션 주인, 댓글 쓴 사람, 옮긴 사람). 팀 키로 했으면 {@code null}. 리뷰면 GitHub 로그인.
	 */
	public record Item(String kind, Instant at, String memberName, CardView.AgentSession session,
			CardView.Overlap overlap, CheckNote archCheck, CardView.Activity activity, StatusMove statusMove,
			Comment comment, Review review) {

		public Item(String kind, Instant at, String memberName, CardView.AgentSession session,
				CardView.Overlap overlap, CheckNote archCheck, CardView.Activity activity, StatusMove statusMove,
				Comment comment) {
			this(kind, at, memberName, session, overlap, archCheck, activity, statusMove, comment, null);
		}
	}

	/**
	 * GitHub PR 리뷰 하나(팀원 또는 봇).
	 * @param state APPROVED, CHANGES_REQUESTED, COMMENTED
	 * @param body 비밀을 가린 본문(최대 4000자). 없으면 {@code null}.
	 */
	public record Review(int prNumber, String prUrl, String author, boolean bot, String state, String body,
			Instant submittedAt, List<ReviewLine> comments) {
	}

	/** 줄 단위 의견. */
	public record ReviewLine(String path, Integer line, String body, Instant createdAt) {
	}

	/**
	 * 다음 AI 세션의 '고칠 것' 한 항목. 훅이 숨은 지시 검사와 2500자 자르기를 한다.
	 * @param kind CHANGES_REQUESTED(리뷰 본문) 또는 LINE(줄 단위 의견)
	 */
	public record ReviewTodo(String kind, Integer prNumber, String author, boolean bot, String path, Integer line,
			String body, Instant at) {
	}

	/** 세션 끝 검사 결과(요약 글은 넣지 않는다). */
	public record CheckNote(String result, String kind, String sessionId) {
	}

	public record StatusMove(CardStatus from, CardStatus to) {
	}

	/**
	 * @param mine 부른 개인 키의 팀원이 쓴 댓글이면 true(고치기·지우기 버튼).
	 * @param mentions 본문에서 부른 같은 팀 팀원 이름.
	 */
	public record Comment(UUID id, UUID memberId, String memberName, String body, Instant createdAt,
			Instant editedAt, boolean mine, List<String> mentions) {
	}

	/**
	 * 아직 답하지 않은 @부름 하나(홈 화면 '나에게 온 것').
	 * @param excerpt 댓글 앞부분(한 줄, 최대 100자)
	 */
	public record Mention(UUID commentId, WorkingNowView.CardRef card, UUID fromMemberId, String fromName,
			String excerpt, Instant at) {
	}

	/** 다음 AI 세션에 넣을 댓글(오래된 것 먼저). 훅이 숨은 지시 검사와 2000자 자르기를 한다. */
	public record ContextComment(String memberName, Instant createdAt, String body) {
	}

}
