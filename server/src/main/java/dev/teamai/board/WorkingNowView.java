package dev.teamai.board;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 팀의 '지금 작업 중' 목록. 파일 출처는 진행 중 AI 세션의 바뀐 파일, 최근 직접 작업(사람 작업)의 파일, 진행 중 카드의 파일
 * 범위(예정 범위, {@code planned = true}) 세 가지다. 두 명 이상이 건드리는 파일(범위 포함)은 {@code overlap = true}다.
 *
 * @param lookup 경로 검색을 했을 때만 채운다
 */
public record WorkingNowView(List<Entry> entries, List<FileRow> files, Lookup lookup) {

	public static final String AI_SESSION = "AI_SESSION";

	public static final String HUMAN_WORK = "HUMAN_WORK";

	/** 연결된 세션이나 직접 작업 없이 진행 중 카드의 예정 범위만 있는 경우. */
	public static final String CARD_SCOPE = "CARD_SCOPE";

	public record CardRef(UUID id, int number, String title) {
	}

	/**
	 * 작업 하나(세션 하나, 팀원의 직접 작업 하나, 또는 카드 범위 하나). {@code agent}는 AI 세션일 때만 있다. {@code source}는 직접
	 * 작업일 때만 있다(가장 최근 출처: {@code ide} 또는 {@code git}).
	 */
	public record Entry(UUID memberId, String memberName, String kind, String agent, CardRef card,
			List<FileItem> files, Instant lastActiveAt, String source) {

		public Entry(UUID memberId, String memberName, String kind, String agent, CardRef card, List<FileItem> files,
				Instant lastActiveAt) {
			this(memberId, memberName, kind, agent, card, files, lastActiveAt, null);
		}

	}

	public record FileItem(String path, boolean planned, boolean overlap) {
	}

	public record FileRow(String path, boolean planned, boolean overlap, List<Worker> workers) {
	}

	public record Worker(UUID memberId, String memberName, String kind, String agent, CardRef card, boolean planned,
			Instant lastActiveAt) {
	}

	public record Lookup(String path, List<Worker> workers) {
	}

}
