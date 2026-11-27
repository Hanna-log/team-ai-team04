package dev.teamai.board;

import java.time.Instant;
import java.util.List;

/** 매일 진행 요약(digest)이 읽는 계획판 기록 모양. */
public final class BoardDigest {

	private BoardDigest() {
	}

	/** 상태가 바뀐 카드 하나. */
	public record CardMove(int number, String title, CardStatus from, CardStatus to, Instant at) {
	}

	/** 겹침 하나: {@code sourceMember}의 세션이 {@code targetMember}의 카드와 겹쳤다. */
	public record OverlapNote(String sourceMember, String targetMember, int cardNumber, String cardTitle,
			List<String> files, boolean humanWork, Instant at) {
	}

	/** 지난 기간에 받은 PR 리뷰 수와 그중 수정 요청 수. */
	public record ReviewCount(int reviews, int changesRequested) {

		public static final ReviewCount NONE = new ReviewCount(0, 0);

	}

}
