package dev.teamai.home;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.teamai.board.CardThread;
import dev.teamai.board.CardView;
import dev.teamai.board.WorkingNowView;
import dev.teamai.session.SessionViews;

/**
 * 홈(오늘) 화면 한 번에 받기.
 * @param viewer 부른 키: 팀 키면 {@code kind = TEAM}이고 팀원 칸이 비어 있다.
 * @param memberCount 지금 팀원 수(나간 팀원 빼고).
 * @param workingCount 지금 AI 세션이나 직접 작업 중인 팀원 수.
 * @param people 지금 작업 중 스트립: 지금 팀원마다 한 줄(작업 중 먼저).
 * @param overlaps 겹침 한 줄에 모을 파일. 기록 키로 부르면 이미 '알고 진행'한 내 겹침은 빠진다.
 * @param inbox 나에게 온 것(최근 먼저). 처리하면 빠진다.
 * @param myCards 기록 키 주인이 맡은 진행 중·할 일 카드. 팀 키면 빈 목록.
 * @param records 팀 기록(최근 먼저).
 */
public record HomeView(Viewer viewer, int memberCount, int workingCount, List<Person> people,
		List<OverlapLine> overlaps, List<InboxItem> inbox, List<MyCard> myCards, List<RecordRow> records) {

	public static final String MENTION = "MENTION";

	public static final String RULE_APPROVAL = "RULE_APPROVAL";

	public static final String HANDOFF = "HANDOFF";

	public record Viewer(String kind, UUID memberId, String memberName) {
	}

	/**
	 * 팀원 한 명의 지금 상태.
	 * @param working AI 세션이나 직접 작업이 지금 있으면 true(카드 예정 범위만 있으면 false).
	 * @param kind 대표 작업 종류({@code AI_SESSION}·{@code HUMAN_WORK}·{@code CARD_SCOPE}). 작업이 없으면 {@code null}.
	 * @param agent AI 세션의 에이전트.
	 * @param source 직접 작업의 출처({@code ide}·{@code git}).
	 * @param file 대표 파일(겹친 파일 먼저). 없으면 {@code null}.
	 * @param fileCount 그 작업의 파일 수(예정 범위 포함).
	 * @param lastActiveAt 마지막 활동. 지금 작업이 없으면 최근 팀 기록의 마지막 때(없으면 {@code null}).
	 * @param kitOutdated 그 팀원의 키트가 서버가 아는 최신보다 낮으면 true('키트 갱신 필요', ops/01).
	 */
	public record Person(UUID memberId, String name, boolean working, String kind, String agent, String source,
			WorkingNowView.CardRef card, String file, boolean filePlanned, int fileCount, boolean overlap,
			Instant lastActiveAt, boolean kitOutdated) {
	}

	/**
	 * 겹친 파일 하나와 그 파일을 건드리는 팀원(한 명에 한 줄).
	 * @param mine 기록 키 주인의 작업도 이 파일을 건드리면 true(알리기·알고 진행 버튼).
	 */
	public record OverlapLine(String path, boolean planned, boolean mine, List<WorkingNowView.Worker> workers) {
	}

	/**
	 * 나에게 온 것 한 줄. {@code kind}에 맞는 칸만 채운다.
	 * @param key 처리 표시 키({@code POST .../home/done}). 규칙 승인 대기는 승인으로 처리돼 {@code null}.
	 * @param text 한 줄 본문(댓글 앞부분, 규칙 파일 경로, 넘겨받은 카드 제목).
	 * @param remainingCount 인수인계의 남은 일 수(이전 담당자 마지막 세션의 정해진 칸).
	 */
	public record InboxItem(String kind, String key, Instant at, String fromName, WorkingNowView.CardRef card,
			String text, UUID versionId, int versionNo, boolean suspicious, int remainingCount) {
	}

	/**
	 * 내 카드 하나.
	 * @param lastSession 이 카드의 가장 최근 세션·직접 작업 한 줄. 없으면 {@code null}.
	 * @param next 다음 AI 세션에 자동으로 넘어갈 것(세션 시작 문맥과 같은 데이터).
	 */
	public record MyCard(UUID id, int number, String title, String status, boolean overlap, LastSession lastSession,
			NextContext next) {
	}

	/** @param text 정해진 칸 한 줄 요약, 없으면 자유 문장 요약, 직접 작업이면 커밋 메시지. */
	public record LastSession(String text, String memberName, String agent, boolean human, boolean active,
			Instant at) {
	}

	/**
	 * 다음 AI 세션 시작 문맥에 들어가는 것. 댓글·고칠 것·인수인계는 {@code GET /api/cards/{id}}(기록 키)와 같은 값이고, 겹침은 훅이 세션
	 * 시작 때 받아 두는 작업 전 겹침 경고 목록과 같은 출처(다른 팀원의 진행 중 작업)다.
	 */
	public record NextContext(List<CardThread.ReviewTodo> reviewTodos, List<CardThread.ContextComment> comments,
			CardView.Handoff handoff, List<OverlapNote> overlaps) {
	}

	public record OverlapNote(String path, String withMemberName, String withKind) {
	}

	public record RecordRow(SessionViews.Item session, WorkingNowView.CardRef card) {
	}

}
