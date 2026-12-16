package dev.teamai.session;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.common.ActivityTime;
import dev.teamai.common.ApiException;
import dev.teamai.common.SecretMasker;
import dev.teamai.ingest.EventService;
import dev.teamai.ingest.EventView;
import dev.teamai.session.internal.AgentSession;
import dev.teamai.session.internal.AgentSessionRepository;
import dev.teamai.session.internal.HumanWorkRepository;
import dev.teamai.session.internal.SessionFile;
import dev.teamai.session.internal.SessionSummaryEdit;
import dev.teamai.session.internal.SessionSummaryEditRepository;
import dev.teamai.session.internal.SessionTestRun;
import dev.teamai.team.AuditLog;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;
import tools.jackson.databind.json.JsonMapper;

/** session 모듈의 공개 API: 세션 목록·상세 조회와 요약 저장. */
@Service
@Transactional(readOnly = true)
public class SessionService {

	static final int MAX_SUMMARY = 4_000;

	private final AgentSessionRepository sessions;

	private final TeamService teams;

	private final EventService events;

	/** 사람 작업 스냅숏은 이 시간이 지나면 겹침 대상에서 뺀다. */
	public static final Duration HUMAN_WORK_TTL = Duration.ofHours(24);

	private final Clock clock;

	/** IDE '편집 중' 스냅숏은 확장이 1분마다 보내므로 이 시간 동안 새 보고가 없으면 뺀다. */
	public static final Duration HUMAN_EDITING_TTL = Duration.ofMinutes(5);

	private final HumanWorkRepository humanWork;

	private final dev.teamai.session.internal.HumanEditingRepository humanEditing;

	private final SessionSummaryEditRepository summaryEdits;

	private final AuditLog audit;

	private static final JsonMapper JSON = JsonMapper.builder().build();

	SessionService(AgentSessionRepository sessions, TeamService teams, EventService events, Optional<Clock> clock,
			HumanWorkRepository humanWork, dev.teamai.session.internal.HumanEditingRepository humanEditing,
			SessionSummaryEditRepository summaryEdits, AuditLog audit) {
		this.summaryEdits = summaryEdits;
		this.audit = audit;
		this.humanWork = humanWork;
		this.humanEditing = humanEditing;
		this.sessions = sessions;
		this.teams = teams;
		this.events = events;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	/** 팀 전체 또는 팀원 한 명의 세션 목록(최근 활동순). 팀 키와 같은 팀 개인 키 모두 볼 수 있다. */
	public List<SessionViews.Item> list(Caller caller, UUID teamId, UUID memberId, int limit) {
		caller.requireTeam(teamId);
		Limit max = Limit.of(Math.clamp(limit, 1, 200));
		List<AgentSession> found = memberId == null ? sessions.findByTeamIdOrderByLastEventAtDesc(teamId, max)
				: sessions.findByTeamIdAndMemberIdOrderByLastEventAtDesc(teamId, memberId, max);
		return toItems(caller, teamId, found);
	}

	public SessionViews.Detail detail(Caller caller, UUID sessionPk) {
		AgentSession session = sessions.findById(sessionPk)
			.orElseThrow(() -> ApiException.notFound("세션을 찾을 수 없습니다."));
		caller.requireTeam(session.getTeamId());
		boolean owner = caller.isMember(session.getMemberId());
		List<UUID> pk = List.of(session.getId());
		List<SessionFile> sessionFiles = sessions.findFiles(pk);
		List<SessionTestRun> sessionTestRuns = sessions.findTestRuns(pk);
		List<SessionViews.FileChange> files = sessionFiles.stream()
			.map(f -> new SessionViews.FileChange(f.getPath(), f.getChangeCount(), f.getLastChangedAt()))
			.toList();
		List<SessionViews.TestRun> testRuns = sessionTestRuns.stream()
			.map(t -> new SessionViews.TestRun(t.getCommand(), t.getResult(), t.getOccurredAt()))
			.toList();
		List<EventView> timeline = events.forSession(session.getMemberId(), session.getSessionId());
		TeamService.MemberDirectory directory = teams.memberDirectory(session.getTeamId());
		int unit = owner ? 0 : directory.activityUnits().getOrDefault(session.getMemberId(), 0);
		// 다른 팀원·팀 키에는 타임라인 대신 시각 없는 작업 흐름을 준다(세션 주인은 자세한 타임라인을 그대로 본다).
		SessionViews.WorkFlow activity = owner ? null : workFlow(timeline);
		if (!owner) {
			// 이벤트 타임라인(프롬프트 제출·도구 실행·응답 완료와 그 시각)은 세션 주인만 본다. 협업에 필요한 것은 요약·바뀐 파일·테스트
			// 결과로 충분하고, 분 단위 활동 목록은 감시로 느껴지기 때문이다. 팀원이 원문 공유를 켜고 보낸 프롬프트만 다른 팀원·팀 키에도 보인다.
			timeline = timeline.stream().filter(EventView::hasPrompt).toList();
		}
		SessionViews.Item item = toItems(null, directory, List.of(session), sessionFiles, sessionTestRuns).getFirst();
		if (unit <= 0) {
			return new SessionViews.Detail(item, owner, files, testRuns, timeline, 0, activity);
		}
		// 세션 주인이 활동 시각 공개 단위를 골랐다: 다른 팀원·팀 키에는 시각을 그 단위로 묶는다(공유한 원문의 시각도).
		return new SessionViews.Detail(coarsen(item, unit), owner,
				files.stream()
					.map(f -> new SessionViews.FileChange(f.path(), f.changeCount(),
							ActivityTime.floor(f.lastChangedAt(), unit)))
					.toList(),
				testRuns.stream()
					.map(t -> new SessionViews.TestRun(t.command(), t.result(), ActivityTime.floor(t.occurredAt(), unit)))
					.toList(),
				timeline.stream()
					.map(ev -> new EventView(ev.id(), ev.memberId(), ev.sessionId(), ev.event(), ev.agent(),
							ActivityTime.floor(ev.occurredAt(), unit), ActivityTime.floor(ev.receivedAt(), unit),
							ev.toolName(), ev.filePath(), ev.testCommand(), ev.testResult(), ev.detail(), ev.prompt()))
					.toList(),
				unit, activity);
	}

	/**
	 * 이벤트를 대화 단위로 묶는다. 질문(UserPromptSubmit)마다 새 대화를 열고, 그 뒤 도구 실행에서 고친 파일과 돌린 테스트를 센다. 첫
	 * 질문 전 활동은 첫 대화에 넣는다. 대화가 하나도 없으면(질문 없이 끝난 세션) {@code null}.
	 */
	private static final Set<String> EDIT_TOOLS = Set.of("Edit", "Write", "MultiEdit", "apply_patch");

	static SessionViews.WorkFlow workFlow(List<EventView> timeline) {
		List<SessionViews.Turn> turns = new java.util.ArrayList<>();
		Set<String> files = new java.util.HashSet<>();
		int tests = 0;
		int failed = 0;
		boolean open = false;
		for (EventView ev : timeline.stream().sorted(Comparator.comparing(EventView::occurredAt,
				Comparator.nullsLast(Comparator.naturalOrder()))).toList()) {
			if ("UserPromptSubmit".equals(ev.event())) {
				if (open) {
					turns.add(new SessionViews.Turn(files.size(), tests, failed));
				}
				files.clear();
				tests = 0;
				failed = 0;
				open = true;
				continue;
			}
			// 파일 읽기 도구에도 경로가 실리므로 편집 도구(키트 lib.py EDIT_TOOLS와 같은 목록)만 고친 파일로 센다.
			if ("PostToolUse".equals(ev.event()) && EDIT_TOOLS.contains(ev.toolName()) && ev.filePath() != null
					&& !ev.filePath().isBlank()) {
				files.add(ev.filePath());
				open = true;
			}
			if (ev.testResult() != null) {
				tests++;
				if ("failed".equals(ev.testResult())) {
					failed++;
				}
				open = true;
			}
		}
		if (open) {
			turns.add(new SessionViews.Turn(files.size(), tests, failed));
		}
		return turns.isEmpty() ? null : new SessionViews.WorkFlow(List.copyOf(turns));
	}

	private static SessionViews.Item coarsen(SessionViews.Item i, int unit) {
		if (unit <= 0) {
			return i;
		}
		Instant started = ActivityTime.floor(i.startedAt(), unit);
		Instant last = ActivityTime.floor(i.lastEventAt(), unit);
		ArchCheckResult arch = i.archCheck() == null ? null
				: new ArchCheckResult(i.archCheck().result(), i.archCheck().summary(), i.archCheck().durationMs(),
						ActivityTime.floor(i.archCheck().checkedAt(), unit), i.archCheck().kind());
		long duration = started == null || last == null ? 0 : Math.max(0, Duration.between(started, last).toSeconds());
		return new SessionViews.Item(i.id(), i.sessionId(), i.memberId(), i.memberName(), i.agent(), started,
				ActivityTime.floor(i.endedAt(), unit), i.closed(), last, i.promptCount(), i.toolCount(),
				i.testsPassed(), i.testsFailed(), i.lastTestResult(), i.summary(),
				ActivityTime.floor(i.summaryAt(), unit), i.changedFiles(), i.structured(), i.cardId(), duration, arch,
				i.commit());
	}

	/** 내 세션의 지금 요약(팀원이 고친 내용 포함). 훅이 새 구간을 이전 요약과 합칠 때 읽는다. 세션 주인의 개인 키로만. */
	@Transactional(readOnly = true)
	public SessionViews.Item summaryOf(Caller caller, String sessionId) {
		caller.requireMemberKey();
		AgentSession session = sessions.findByMemberIdAndSessionId(caller.memberId(), sessionId)
			.orElseThrow(() -> ApiException.notFound("내 키로 기록된 세션이 아닙니다."));
		return toItems(session.getTeamId(), List.of(session)).getFirst();
	}

	/** 세션 요약 저장. 세션 주인의 개인 키로만 쓸 수 있다. */
	@Transactional
	public SessionViews.Item saveSummary(Caller caller, String sessionId, String summary) {
		return saveSummary(caller, sessionId, summary, null);
	}

	/**
	 * 세션 요약 저장. 정해진 칸이 있으면 검사·자르기·비밀 가리기 뒤 저장하고, 자유 문장이 없으면 칸에서 글을 만든다.
	 * 정해진 칸이 없으면 옛 자유 문장 요약으로 저장한다.
	 */
	@Transactional
	public SessionViews.Item saveSummary(Caller caller, String sessionId, String summary, StructuredSummary structured) {
		caller.requireMemberKey();
		AgentSession session = sessions.findByMemberIdAndSessionId(caller.memberId(), sessionId)
			.orElseThrow(() -> ApiException.notFound("내 키로 기록된 세션이 아닙니다."));
		applySummary(session, summary, structured);
		return toItems(session.getTeamId(), List.of(session)).getFirst();
	}

	private void applySummary(AgentSession session, String summary, StructuredSummary structured) {
		StructuredSummary fields = StructuredSummary.sanitize(structured);
		String cleaned = summary == null ? null : summary.strip();
		if ((cleaned == null || cleaned.isEmpty()) && fields != null) {
			cleaned = fields.toText();
		}
		if (cleaned == null || cleaned.isEmpty()) {
			throw ApiException.badRequest("요약이 비어 있습니다.");
		}
		String text = SecretMasker.maskAndTruncate(cleaned, MAX_SUMMARY);
		if (fields == null) {
			session.updateSummary(text, clock.instant());
		}
		else {
			session.updateSummary(text, fields.headline(), fields.status(), join(fields.done()),
					join(fields.decisions()), join(fields.headsUp()), join(fields.remaining()), clock.instant());
		}
	}

	/**
	 * 웹에서 내 세션 요약을 고친다. 세션 주인의 개인 키로만. 고치기 전·후를 편집 이력에 남기고 감사 기록에도 남긴다.
	 * 정해진 칸을 보내면 칸에서 글을 다시 만든다. 다음 자동 요약은 고친 요약을 이전 요약으로 받아 이어 붙인다.
	 */
	@Transactional
	public SessionViews.Item editSummary(Caller caller, UUID sessionPk, String summary, StructuredSummary structured) {
		caller.requireMemberKey();
		AgentSession session = sessions.findById(sessionPk)
			.orElseThrow(() -> ApiException.notFound("세션을 찾을 수 없습니다."));
		caller.requireTeam(session.getTeamId());
		if (!caller.isMember(session.getMemberId())) {
			throw ApiException.forbidden("내 세션 요약만 고칠 수 있습니다.");
		}
		if (session.getCommitHash() != null) {
			throw ApiException.badRequest("직접 작업 커밋은 요약 대신 커밋 메시지라 고칠 수 없습니다.");
		}
		String before = session.getSummary() == null ? null : snapshotJson(session);
		applySummary(session, summary, structured);
		Instant now = clock.instant();
		session.markSummaryEdited(now);
		summaryEdits.save(new SessionSummaryEdit(session.getTeamId(), session.getId(), caller.memberId(), now, before,
				snapshotJson(session)));
		audit.record(caller, AuditLog.Action.SUMMARY_EDITED, SecretMasker.maskAndTruncate(session.getSessionId(), 200),
				null);
		return toItems(session.getTeamId(), List.of(session)).getFirst();
	}

	/** 요약 편집 이력(최근 것 먼저). 같은 팀의 팀 키·팀원 키 모두 볼 수 있다. */
	public List<SessionViews.SummaryEdit> summaryEdits(Caller caller, UUID sessionPk) {
		AgentSession session = sessions.findById(sessionPk)
			.orElseThrow(() -> ApiException.notFound("세션을 찾을 수 없습니다."));
		caller.requireTeam(session.getTeamId());
		Map<UUID, String> names = teams.members(session.getTeamId())
			.stream()
			.collect(Collectors.toMap(MemberInfo::id, MemberInfo::name, (a, b) -> a));
		return summaryEdits.findBySessionPkOrderByEditedAtDesc(sessionPk)
			.stream()
			.map(e -> new SessionViews.SummaryEdit(e.getId(), e.getEditedAt(), e.getMemberId(),
					names.getOrDefault(e.getMemberId(), "(알 수 없음)"), snapshot(e.getBeforeJson()),
					snapshot(e.getAfterJson())))
			.toList();
	}

	/** 지운 카드에 붙어 있던 세션을 떼어 낸다(세션 기록은 남긴다). board 모듈의 카드 삭제 트랜잭션 안에서만 부른다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void unlinkCard(UUID teamId, UUID cardId) {
		sessions.unlinkCard(teamId, cardId);
	}

	private static String snapshotJson(AgentSession s) {
		return JSON.writeValueAsString(new SessionViews.SummarySnapshot(s.getSummary(), structured(s)));
	}

	private static SessionViews.SummarySnapshot snapshot(String json) {
		return json == null ? null : JSON.readValue(json, SessionViews.SummarySnapshot.class);
	}

	private static String join(List<String> items) {
		return items.isEmpty() ? null : String.join("\n", items);
	}

	private static List<String> split(String joined) {
		return joined == null || joined.isEmpty() ? List.of() : List.of(joined.split("\n"));
	}

	private static StructuredSummary structured(AgentSession s) {
		if (s.getSummaryHeadline() == null && s.getSummaryStatus() == null && s.getSummaryDone() == null
				&& s.getSummaryDecisions() == null && s.getSummaryHeadsUp() == null && s.getSummaryRemaining() == null) {
			return null;
		}
		return new StructuredSummary(s.getSummaryHeadline(), s.getSummaryStatus(), split(s.getSummaryDone()),
				split(s.getSummaryDecisions()), split(s.getSummaryHeadsUp()), split(s.getSummaryRemaining()));
	}

	private static ArchCheckResult archCheck(AgentSession s) {
		if (s.getArchResult() == null) {
			return null;
		}
		return new ArchCheckResult(s.getArchResult(), s.getArchSummary(),
				s.getArchDurationMs() == null ? 0 : s.getArchDurationMs(), s.getArchCheckedAt(), s.getArchKind());
	}

	/** 지정한 작업 카드들에 연결된 세션을 카드별로 묶어 반환한다(각 카드 안에서 최근 활동순). */
	public Map<UUID, List<SessionViews.Item>> listByCards(Caller caller, UUID teamId, Collection<UUID> cardIds) {
		caller.requireTeam(teamId);
		if (cardIds == null || cardIds.isEmpty()) {
			return Map.of();
		}
		List<AgentSession> found = sessions.findByTeamIdAndCardIdInOrderByLastEventAtDesc(teamId, cardIds);
		if (found.isEmpty()) {
			return Map.of();
		}
		Map<UUID, UUID> cardBySessionPk = found.stream()
			.collect(Collectors.toMap(AgentSession::getId, AgentSession::getCardId));
		return toItems(caller, teamId, found).stream()
			.collect(Collectors.groupingBy(item -> cardBySessionPk.get(item.id()), LinkedHashMap::new,
					Collectors.toList()));
	}

	/** 매일 진행 요약용: {@code since} 이후 활동이 있는 팀 세션(오래된 순). 호출자 검증은 digest가 맡는다. */
	public List<SessionViews.Item> activeSince(UUID teamId, Instant since) {
		return toItems(teamId, sessions.findByTeamIdAndLastEventAtGreaterThanEqualOrderByLastEventAtAsc(teamId, since));
	}

	/** 알림용: 팀원의 세션 ID로 세션 하나(검사 결과·카드·닫힘 포함). 호출자 검증은 부르는 쪽이 맡는다. */
	public Optional<SessionViews.Item> findItem(UUID teamId, UUID memberId, String sessionId) {
		return sessions.findByMemberIdAndSessionId(memberId, sessionId)
			.filter(s -> s.getTeamId().equals(teamId))
			.map(s -> toItems(teamId, List.of(s)).getFirst());
	}

	/**
	 * 개인 키 주인의 세션 ID로 세션 기본 키를 찾는다. 아직 없는 세션이면 빈 값이고, 다른 팀의 세션이면 404다.
	 */
	public Optional<UUID> findOwnSession(Caller caller, String sessionId) {
		caller.requireMemberKey();
		Optional<UUID> own = sessions.findByMemberIdAndSessionId(caller.memberId(), sessionId).map(AgentSession::getId);
		if (own.isEmpty() && sessions.existsBySessionIdAndTeamIdNot(sessionId, caller.teamId())) {
			throw ApiException.notFound("세션을 찾을 수 없습니다.");
		}
		return own;
	}

	/** 겹침 계산용: 지정한 작업 카드들에 연결된 세션의 바뀐 파일을 카드별로 모은다. 호출자 검증은 board가 맡는다. */
	public Map<UUID, Set<String>> changedFilesByCards(UUID teamId, Collection<UUID> cardIds) {
		if (cardIds == null || cardIds.isEmpty()) {
			return Map.of();
		}
		List<AgentSession> found = sessions.findByTeamIdAndCardIdInOrderByLastEventAtDesc(teamId, cardIds);
		if (found.isEmpty()) {
			return Map.of();
		}
		Map<UUID, UUID> cardBySessionPk = found.stream()
			.collect(Collectors.toMap(AgentSession::getId, AgentSession::getCardId));
		return sessions.findFiles(cardBySessionPk.keySet())
			.stream()
			.collect(Collectors.groupingBy(f -> cardBySessionPk.get(f.getSessionPk()),
					Collectors.mapping(SessionFile::getPath, Collectors.toCollection(TreeSet::new))));
	}

	/**
	 * 겹침 계산용: 같은 팀 팀원들의 최근({@link #HUMAN_WORK_TTL} 안) 사람 작업 파일을 팀원별로 모은다. 파일이 없는 스냅숏은 뺀다.
	 * 호출자 검증은 board가 맡는다.
	 */
	public Map<UUID, Set<String>> recentHumanWork(UUID teamId) {
		Map<UUID, Set<String>> result = new LinkedHashMap<>();
		recentHuman(teamId).forEach((member, snap) -> result.put(member, snap.files()));
		return result;
	}

	/** @param source 가장 최근 스냅숏의 출처: {@link ActiveWork#IDE}(IDE 편집 중) 또는 {@link ActiveWork#GIT}(git 훅). */
	private record HumanSnap(Set<String> files, Instant at, String source) {
	}

	/** git 훅 스냅숏({@link #HUMAN_WORK_TTL})과 IDE 편집 중 스냅숏({@link #HUMAN_EDITING_TTL})을 팀원별로 합친다. 쿼리 두 번. */
	private Map<UUID, HumanSnap> recentHuman(UUID teamId) {
		Instant now = clock.instant();
		Map<UUID, HumanSnap> result = new LinkedHashMap<>();
		java.util.function.BiConsumer<UUID, HumanSnap> merge = (member, snap) -> {
			if (snap.files().isEmpty()) {
				return;
			}
			result.merge(member, snap, (a, b) -> {
				Set<String> all = new TreeSet<>(a.files());
				all.addAll(b.files());
				return a.at().isAfter(b.at()) ? new HumanSnap(all, a.at(), a.source()) : new HumanSnap(all, b.at(), b.source());
			});
		};
		humanWork.findByTeamIdAndRecordedAtAfter(teamId, now.minus(HUMAN_WORK_TTL))
			.forEach(h -> merge.accept(h.getMemberId(),
					new HumanSnap(splitFiles(h.getFiles()), h.getRecordedAt(), ActiveWork.GIT)));
		humanEditing.findByTeamIdAndRecordedAtAfter(teamId, now.minus(HUMAN_EDITING_TTL))
			.forEach(h -> merge.accept(h.getMemberId(),
					new HumanSnap(splitFiles(h.getFiles()), h.getRecordedAt(), ActiveWork.IDE)));
		return result;
	}

	private static Set<String> splitFiles(String files) {
		return files.isEmpty() ? Set.of() : new TreeSet<>(List.of(files.split("\n")));
	}

	/**
	 * 지금 작업 중 보기용: 끝나지 않은 세션({@link #HUMAN_WORK_TTL} 안에 움직인 것)과 최근 직접 작업을 최근 순으로 모은다. 쿼리 수는
	 * 세션·파일·직접 작업 세 번으로 일정하다. 호출자 검증은 board가 맡는다.
	 */
	public List<ActiveWork> activeWork(UUID teamId) {
		Instant since = clock.instant().minus(HUMAN_WORK_TTL);
		List<AgentSession> open = sessions.findByTeamIdAndClosedFalseAndLastEventAtAfterOrderByLastEventAtDesc(teamId,
				since);
		Map<UUID, List<String>> files = open.isEmpty() ? Map.of()
				: sessions.findFiles(open.stream().map(AgentSession::getId).toList())
					.stream()
					.collect(Collectors.groupingBy(SessionFile::getSessionPk,
							Collectors.mapping(SessionFile::getPath, Collectors.toList())));
		List<ActiveWork> result = new java.util.ArrayList<>();
		open.forEach(s -> result.add(new ActiveWork(s.getMemberId(), false, s.getAgent(), s.getSessionId(),
				s.getCardId(), files.getOrDefault(s.getId(), List.of()).stream().sorted().toList(), s.getLastEventAt())));
		recentHuman(teamId).forEach((member, snap) -> result
			.add(new ActiveWork(member, true, null, null, null, List.copyOf(snap.files()), snap.at(), snap.source())));
		result.sort(Comparator.comparing(ActiveWork::lastActiveAt).reversed());
		return result;
	}

	/** 같은 팀 카드인지 검증된 뒤 세션을 작업 카드에 연결한다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void linkCard(UUID teamId, UUID sessionPk, UUID cardId) {
		sessions.findById(sessionPk)
			.filter(session -> session.getTeamId().equals(teamId))
			.ifPresent(session -> session.linkCard(cardId));
	}

	private List<SessionViews.Item> toItems(UUID teamId, List<AgentSession> found) {
		return toItems(null, teamId, found);
	}

	/**
	 * {@code viewer}가 있으면 그 사람이 보는 목록이다: 활동 시각 공개 단위를 고른 다른 팀원의 세션 시각을 그 단위로 묶는다(본인 세션은
	 * 그대로, 팀 키는 모두 묶음).
	 */
	private List<SessionViews.Item> toItems(Caller viewer, UUID teamId, List<AgentSession> found) {
		if (found.isEmpty()) {
			return List.of();
		}
		List<UUID> pks = found.stream().map(AgentSession::getId).toList();
		return toItems(viewer, teams.memberDirectory(teamId), found, sessions.findFiles(pks),
				sessions.findTestRuns(pks));
	}

	private List<SessionViews.Item> toItems(Caller viewer, TeamService.MemberDirectory directory,
			List<AgentSession> found, List<SessionFile> sessionFiles, List<SessionTestRun> sessionTestRuns) {
		List<SessionViews.Item> items = toItems(directory.names(), found, sessionFiles, sessionTestRuns);
		if (viewer == null || directory.activityUnits().isEmpty()) {
			return items;
		}
		return items.stream()
			.map(i -> viewer.isMember(i.memberId()) ? i
					: coarsen(i, directory.activityUnits().getOrDefault(i.memberId(), 0)))
			.toList();
	}

	private List<SessionViews.Item> toItems(Map<UUID, String> names, List<AgentSession> found,
			List<SessionFile> sessionFiles, List<SessionTestRun> sessionTestRuns) {
		if (found.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<String>> files = sessionFiles.stream()
			.collect(Collectors.groupingBy(SessionFile::getSessionPk,
					Collectors.mapping(SessionFile::getPath, Collectors.toList())));
		Map<UUID, SessionTestRun> lastTest = sessionTestRuns.stream()
			.collect(Collectors.toMap(SessionTestRun::getSessionPk, Function.identity(),
					(a, b) -> b.getOccurredAt().isBefore(a.getOccurredAt()) ? a : b));
		return found.stream()
			.sorted(Comparator.comparing(AgentSession::getLastEventAt).reversed())
			.map(s -> new SessionViews.Item(s.getId(), s.getSessionId(), s.getMemberId(),
					names.getOrDefault(s.getMemberId(), "(알 수 없음)"), s.getAgent(), s.getStartedAt(),
					s.getEndedAt(), s.isClosed(), s.getLastEventAt(), s.getPromptCount(), s.getToolCount(),
					s.getTestsPassed(), s.getTestsFailed(),
					Optional.ofNullable(lastTest.get(s.getId())).map(SessionTestRun::getResult).orElse(null),
					s.getSummary(), s.getSummaryAt(), files.getOrDefault(s.getId(), List.of()), structured(s),
					s.getCardId(), Math.max(0, Duration.between(s.getStartedAt(), s.getLastEventAt()).toSeconds()),
					archCheck(s), s.isHuman() && s.getCommitHash() != null
							? new SessionViews.Commit(s.getCommitHash(), s.getSummary(), s.getCommitBranch())
							: null))
			.toList();
	}

}
