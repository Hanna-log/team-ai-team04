package dev.teamai.search;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 기록 검색 결과 한 쪽. 최신순이고 {@code nextCursor}가 있으면 다음 쪽이 있다.
 */
public record SearchView(List<Hit> items, String nextCursor) {

	/** 세션(AI 세션 요약·바뀐 파일). */
	public static final String SESSION = "session";

	/** 직접 작업 커밋(메시지·파일). */
	public static final String COMMIT = "commit";

	/** 팀에 공유된 원문. */
	public static final String PROMPT = "prompt";

	/** 카드 제목·설명. */
	public static final String CARD = "card";

	/** 카드 대화 댓글. */
	public static final String COMMENT = "comment";

	/** PR 리뷰 본문과 줄 의견. */
	public static final String REVIEW = "review";

	/** 인수인계(카드 담당자가 사람에서 사람으로 바뀜). */
	public static final String HANDOFF = "handoff";

	public static final List<String> KINDS = List.of(SESSION, COMMIT, PROMPT, CARD, COMMENT, REVIEW, HANDOFF);

	/**
	 * 결과 한 줄. 서버는 HTML을 만들지 않고 글자와 강조 위치만 준다.
	 *
	 * @param memberId 기록의 팀원(리뷰는 GitHub 아이디라 없음, 인수인계는 넘겨받은 팀원)
	 * @param memberLeft 그 팀원이 나간 팀원이면 참
	 * @param actor 팀원이 아닌 주체: 리뷰는 GitHub 아이디, 인수인계는 넘겨준 팀원 이름
	 * @param title 결과 제목(세션 한 줄 요약, 커밋 메시지, 카드 제목 등)
	 * @param field 일치한 칸({@code headline}, {@code done}, {@code decisions}, {@code headsUp}, {@code remaining},
	 * {@code summary}, {@code file}, {@code prompt}, {@code message}, {@code title}, {@code description},
	 * {@code comment}, {@code review}, {@code reviewLine}). 검색어 없이 거르기만 했으면 대표 칸.
	 * @param snippet 일치한 칸의 앞뒤 문맥 조각(줄바꿈은 " · ", 잘린 쪽은 "…")
	 * @param highlights {@code snippet} 안에서 검색어가 든 곳(UTF-16 위치, 끝은 포함 안 함)
	 * @param files 세션·커밋이 바꾼 파일 중 보여 줄 것(일치한 파일 먼저, 최대 3개). 줄 의견은 그 경로.
	 * @param fileCount 바꾼 파일 전체 수
	 */
	public record Hit(String kind, UUID id, Instant at, UUID memberId, String memberName, boolean memberLeft,
			String actor, String title, String field, String snippet, List<Range> highlights, List<String> files,
			int fileCount, Target target) {
	}

	public record Range(int start, int end) {
	}

	/**
	 * 누르면 갈 곳. 세션·커밋·원문은 {@code sessionPk}, 카드·댓글·리뷰·인수인계는 {@code cardId}·{@code cardNumber}.
	 */
	public record Target(UUID sessionPk, UUID cardId, Integer cardNumber, String commitHash, Integer prNumber,
			String prUrl) {
	}

}
