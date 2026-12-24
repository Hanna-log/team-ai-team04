package dev.teamai.home;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.BoardService;
import dev.teamai.board.CardStatus;
import dev.teamai.board.CardThread;
import dev.teamai.board.CardThreadService;
import dev.teamai.board.CardView;
import dev.teamai.board.WorkingNowView;
import dev.teamai.common.ApiException;
import dev.teamai.home.internal.InboxDone;
import dev.teamai.home.internal.InboxDoneRepository;
import dev.teamai.rules.RuleViews;
import dev.teamai.rules.RulesService;
import dev.teamai.session.SessionService;
import dev.teamai.session.SessionViews;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/**
 * 홈(오늘) 화면 묶음 API. 같은 팀의 팀 키와 개인 키 모두 읽는다. 팀 키로 부르면 '팀 전체' 기준(내 카드 없음, 규칙 승인 대기는 보기만)이다.
 */
@Service
@Transactional(readOnly = true)
public class HomeService {

	/** @부름을 찾는 기간. */
	static final Duration MENTION_WINDOW = Duration.ofDays(14);

	/** '알고 진행'한 겹침을 겹침 한 줄에서 숨기는 기간. */
	static final Duration CONTINUED_WINDOW = Duration.ofHours(12);

	/** '받기'·'알고 진행'을 되돌릴 수 있는 시간. 화면은 몇 초만 '되돌리기'를 보이고, 서버는 느린 연결을 생각해 넉넉히 받는다. */
	public static final Duration UNDO_WINDOW = Duration.ofSeconds(60);

	static final int RECORD_LIMIT = 40;

	static final int MY_CARD_LIMIT = 8;

	private static final Pattern DONE_KEY = Pattern
		.compile("^(mention|handoff):[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[0-9]{1,20})?$");

	private final BoardService board;

	private final CardThreadService threads;

	private final SessionService sessions;

	private final RulesService rules;

	private final TeamService teams;

	private final InboxDoneRepository done;

	private final Clock clock;

	HomeService(BoardService board, CardThreadService threads, SessionService sessions, RulesService rules,
			TeamService teams, InboxDoneRepository done, Optional<Clock> clock) {
		this.board = board;
		this.threads = threads;
		this.sessions = sessions;
		this.rules = rules;
		this.teams = teams;
		this.done = done;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	public HomeView home(Caller caller, UUID teamId) {
		caller.requireTeam(teamId);
		if (caller.isIntegration()) {
			throw ApiException.forbidden("홈 화면은 팀 키나 개인 키로만 볼 수 있습니다.");
		}
		Instant now = clock.instant();
		List<MemberInfo> active = teams.activeMembers(teamId);
		MemberInfo me = caller.isMember()
				? active.stream().filter(m -> caller.isMember(m.id())).findFirst().orElse(null) : null;

		WorkingNowView working = board.workingNow(caller, teamId, null);
		List<CardView> cards = board.list(caller, teamId);
		Map<UUID, WorkingNowView.CardRef> refs = new HashMap<>();
		cards.forEach(c -> refs.put(c.id(), new WorkingNowView.CardRef(c.id(), c.number(), c.title())));
		List<SessionViews.Item> recent = sessions.list(caller, teamId, null, RECORD_LIMIT);

		List<HomeView.Person> people = people(active, working, recent, cards, refs);
		int workingCount = (int) people.stream().filter(HomeView.Person::working).count();

		Set<String> continued = me == null ? Set.of()
				: board.continuedPaths(teamId, me.id(), now.minus(CONTINUED_WINDOW));
		List<HomeView.OverlapLine> overlaps = overlaps(working, me, continued);

		Set<String> doneKeys = me == null ? Set.of()
				: done.findByMemberId(me.id()).stream().map(InboxDone::getItemKey).collect(Collectors.toSet());
		List<HomeView.InboxItem> inbox = new ArrayList<>();
		if (me != null) {
			for (CardThread.Mention m : threads.openMentions(caller, teamId, now.minus(MENTION_WINDOW))) {
				String key = "mention:" + m.commentId();
				if (!doneKeys.contains(key)) {
					inbox.add(new HomeView.InboxItem(HomeView.MENTION, key, m.at(), m.fromName(), m.card(),
							m.excerpt(), null, 0, false, 0));
				}
			}
		}
		for (RuleViews.PendingChange p : rules.pending(teamId)) {
			if (!"PENDING".equals(p.status()) || (me != null && me.name().equals(p.memberName()))) {
				continue;
			}
			inbox.add(new HomeView.InboxItem(HomeView.RULE_APPROVAL, null, p.occurredAt(), p.memberName(), null,
					p.path(), p.versionId(), p.versionNo(), p.suspicious(), 0));
		}

		List<HomeView.MyCard> myCards = new ArrayList<>();
		if (me != null) {
			List<CardView> mine = cards.stream()
				.filter(c -> c.assignee() != null && c.assignee().memberId().equals(me.id()))
				.filter(c -> c.status() == CardStatus.IN_PROGRESS || c.status() == CardStatus.TODO)
				.sorted(Comparator.comparing((CardView c) -> c.status() == CardStatus.IN_PROGRESS ? 0 : 1)
					.thenComparing(CardView::number))
				.limit(MY_CARD_LIMIT)
				.toList();
			inbox.addAll(handoffs(teamId, me, mine, doneKeys));
			for (CardView c : mine) {
				myCards.add(myCard(caller, c, me, working));
			}
		}
		inbox.sort(Comparator.comparing(HomeView.InboxItem::at, Comparator.nullsLast(Comparator.reverseOrder())));

		List<HomeView.RecordRow> records = recent.stream()
			.map(s -> new HomeView.RecordRow(s, s.cardId() == null ? null : refs.get(s.cardId())))
			.toList();
		HomeView.Viewer viewer = new HomeView.Viewer(caller.kind().name(), me == null ? null : me.id(),
				me == null ? null : me.name());
		return new HomeView(viewer, active.size(), workingCount, people, overlaps, inbox, myCards, records);
	}

	/** '나에게 온 것' 한 줄을 처리함으로 남긴다. 개인 키만. 이미 처리했으면 그대로 둔다. */
	@Transactional
	public void markDone(Caller caller, UUID teamId, String key) {
		caller.requireTeam(teamId);
		caller.requireMemberKey();
		String k = key == null ? "" : key.strip();
		if (!DONE_KEY.matcher(k).matches()) {
			throw ApiException.badRequest("처리할 항목 키가 올바르지 않습니다.");
		}
		if (!done.existsByMemberIdAndItemKey(caller.memberId(), k)) {
			done.save(new InboxDone(teamId, caller.memberId(), k, clock.instant()));
		}
	}

	/** '받기' 되돌리기(ui/02): 본인이 {@link #UNDO_WINDOW} 안에 남긴 처리 표시만 지운다. 없으면 404, 시간이 지났으면 409. */
	@Transactional
	public void undoDone(Caller caller, UUID teamId, String key) {
		caller.requireTeam(teamId);
		caller.requireMemberKey();
		String k = key == null ? "" : key.strip();
		InboxDone row = done.findByMemberIdAndItemKey(caller.memberId(), k)
			.filter(d -> d.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("되돌릴 처리 표시를 찾을 수 없습니다."));
		if (row.getDoneAt().isBefore(clock.instant().minus(UNDO_WINDOW))) {
			throw ApiException.conflict("되돌릴 수 있는 시간이 지났어요.");
		}
		done.delete(row);
	}

	/** 홈 화면 '알고 진행': 겹친 파일을 알고 계속 고친다는 기록을 카드 활동에 남긴다. 남긴 기록 아이디는 되돌리기에 쓴다. */
	@Transactional
	public List<UUID> continueOverlap(Caller caller, UUID teamId, String path) {
		if (path == null || path.isBlank()) {
			throw ApiException.badRequest("파일 경로가 필요합니다.");
		}
		return board.continueOverlap(caller, teamId, path);
	}

	/** '알고 진행' 되돌리기(ui/02): 본인이 {@link #UNDO_WINDOW} 안에 남긴 기록만 지운다. */
	@Transactional
	public void undoContinueOverlap(Caller caller, UUID teamId, List<UUID> undoIds) {
		board.undoContinueOverlap(caller, teamId, undoIds == null ? List.of() : undoIds,
				clock.instant().minus(UNDO_WINDOW));
	}

	static List<HomeView.Person> people(List<MemberInfo> active, WorkingNowView working,
			List<SessionViews.Item> recent, List<CardView> cards, Map<UUID, WorkingNowView.CardRef> refs) {
		Map<UUID, List<WorkingNowView.Entry>> byMember = new LinkedHashMap<>();
		working.entries().forEach(e -> byMember.computeIfAbsent(e.memberId(), k -> new ArrayList<>()).add(e));
		Map<UUID, Instant> lastSeen = new HashMap<>();
		recent.forEach(s -> lastSeen.merge(s.memberId(), s.lastEventAt(), (a, b) -> a.isAfter(b) ? a : b));

		Set<UUID> activeCardIds = cards.stream()
			.filter(c -> c.status() == CardStatus.IN_PROGRESS || c.status() == CardStatus.IN_REVIEW)
			.map(CardView::id)
			.collect(Collectors.toSet());
		Map<UUID, WorkingNowView.CardRef> recentActiveCard = new HashMap<>();
		for (SessionViews.Item s : recent) {
			if (s.cardId() != null && activeCardIds.contains(s.cardId())) {
				WorkingNowView.CardRef ref = refs.get(s.cardId());
				if (ref != null) {
					recentActiveCard.putIfAbsent(s.memberId(), ref);
				}
			}
		}
		Map<UUID, WorkingNowView.CardRef> assignedActiveCard = new HashMap<>();
		cards.stream()
			.filter(c -> c.assignee() != null && activeCardIds.contains(c.id()))
			.sorted(Comparator.comparing((CardView c) -> c.status() == CardStatus.IN_PROGRESS ? 0 : 1)
				.thenComparing(CardView::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
				.thenComparing(CardView::number))
			.forEach(c -> {
				WorkingNowView.CardRef ref = refs.get(c.id());
				if (ref != null) {
					assignedActiveCard.putIfAbsent(c.assignee().memberId(), ref);
				}
			});

		List<HomeView.Person> result = new ArrayList<>();
		for (MemberInfo m : active) {
			List<WorkingNowView.Entry> entries = byMember.getOrDefault(m.id(), List.of());
			WorkingNowView.Entry main = entries.stream()
				.filter(e -> !WorkingNowView.CARD_SCOPE.equals(e.kind()))
				.findFirst()
				.orElse(entries.isEmpty() ? null : entries.getFirst());
			WorkingNowView.CardRef fallbackCard = recentActiveCard.containsKey(m.id()) ? recentActiveCard.get(m.id())
					: assignedActiveCard.get(m.id());
			if (main == null) {
				result.add(new HomeView.Person(m.id(), m.name(), false, null, null, null, fallbackCard, null, false, 0,
						false, lastSeen.get(m.id()), m.kitOutdated()));
				continue;
			}
			WorkingNowView.FileItem file = main.files()
				.stream()
				.filter(f -> f.overlap() && !f.planned())
				.findFirst()
				.or(() -> main.files().stream().filter(f -> !f.planned()).findFirst())
				.or(() -> main.files().stream().findFirst())
				.orElse(null);
			boolean overlap = entries.stream().flatMap(e -> e.files().stream()).anyMatch(WorkingNowView.FileItem::overlap);
			boolean isWorking = !WorkingNowView.CARD_SCOPE.equals(main.kind());
			WorkingNowView.CardRef card = main.card() != null ? main.card() : fallbackCard;
			result.add(new HomeView.Person(m.id(), m.name(), isWorking, main.kind(), main.agent(), main.source(), card,
					file == null ? null : file.path(), file != null && file.planned(), main.files().size(), overlap,
					main.lastActiveAt(), m.kitOutdated()));
		}
		result.sort(Comparator.comparing((HomeView.Person p) -> p.working() ? 0 : 1)
			.thenComparing(HomeView.Person::lastActiveAt, Comparator.nullsLast(Comparator.reverseOrder())));
		return result;
	}

	private static List<HomeView.OverlapLine> overlaps(WorkingNowView working, MemberInfo me, Set<String> continued) {
		List<HomeView.OverlapLine> lines = new ArrayList<>();
		for (WorkingNowView.FileRow row : working.files()) {
			if (!row.overlap()) {
				continue;
			}
			Map<UUID, WorkingNowView.Worker> one = new LinkedHashMap<>();
			row.workers().forEach(w -> one.putIfAbsent(w.memberId(), w));
			if (one.size() < 2) {
				continue;
			}
			boolean mine = me != null && one.containsKey(me.id());
			if (mine && continued.contains(row.path())) {
				continue;
			}
			lines.add(new HomeView.OverlapLine(row.path(), row.planned(), mine, List.copyOf(one.values())));
		}
		// 내 겹침 먼저, 실제로 바뀐 파일 먼저.
		lines.sort(Comparator.comparing((HomeView.OverlapLine l) -> l.mine() ? 0 : 1)
			.thenComparing(HomeView.OverlapLine::planned));
		return lines;
	}

	private List<HomeView.InboxItem> handoffs(UUID teamId, MemberInfo me, List<CardView> mine, Set<String> doneKeys) {
		List<CardView> withHandoff = mine.stream()
			.filter(c -> c.handoff() != null && !c.handoff().sessions().isEmpty())
			.toList();
		Map<UUID, Instant> assigned = board.lastAssignedTo(teamId, me.id(),
				withHandoff.stream().map(CardView::id).toList());
		List<HomeView.InboxItem> items = new ArrayList<>();
		for (CardView c : withHandoff) {
			Instant at = assigned.get(c.id());
			if (at == null) {
				continue;
			}
			String key = "handoff:" + c.id() + ":" + at.toEpochMilli();
			boolean started = c.sessions()
				.stream()
				.anyMatch(s -> me.name().equals(s.memberName()) && s.lastEventAt() != null && s.lastEventAt().isAfter(at));
			if (started || doneKeys.contains(key)) {
				continue;
			}
			CardView.HandoffSession last = c.handoff().sessions().getFirst();
			String from = c.activities()
				.stream()
				.filter(a -> "ASSIGNEE_CHANGED".equals(a.kind()) && me.name().equals(a.toMemberName()))
				.map(CardView.Activity::fromMemberName)
				.filter(Objects::nonNull)
				.findFirst()
				.orElse(last.memberName());
			int remaining = last.structured() == null || last.structured().remaining() == null ? 0
					: last.structured().remaining().size();
			items.add(new HomeView.InboxItem(HomeView.HANDOFF, key, at, from,
					new WorkingNowView.CardRef(c.id(), c.number(), c.title()), c.title(), null, 0, false, remaining));
		}
		return items;
	}

	private HomeView.MyCard myCard(Caller caller, CardView c, MemberInfo me, WorkingNowView working) {
		CardView withContext = threads.cardWithContext(caller, c.id());
		List<HomeView.OverlapNote> notes = new ArrayList<>();
		for (WorkingNowView.FileRow row : working.files()) {
			if (!row.overlap()) {
				continue;
			}
			boolean minePart = row.workers()
				.stream()
				.anyMatch(w -> w.memberId().equals(me.id()) && w.card() != null && w.card().id().equals(c.id()));
			if (!minePart) {
				continue;
			}
			Set<UUID> seen = new java.util.HashSet<>();
			for (WorkingNowView.Worker w : row.workers()) {
				if (!w.memberId().equals(me.id()) && seen.add(w.memberId())) {
					notes.add(new HomeView.OverlapNote(row.path(), w.memberName(), w.kind()));
				}
			}
		}
		HomeView.LastSession last = c.sessions()
			.stream()
			.max(Comparator.comparing(CardView.AgentSession::lastEventAt, Comparator.nullsFirst(Comparator.naturalOrder())))
			.map(HomeService::lastSession)
			.orElse(null);
		HomeView.NextContext next = new HomeView.NextContext(
				withContext.reviewTodos() == null ? List.of() : withContext.reviewTodos(),
				withContext.recentComments() == null ? List.of() : withContext.recentComments(), withContext.handoff(),
				notes);
		return new HomeView.MyCard(c.id(), c.number(), c.title(), c.status().name(), !notes.isEmpty(), last, next);
	}

	private static HomeView.LastSession lastSession(CardView.AgentSession s) {
		String text;
		if (s.commit() != null) {
			text = s.commit().message();
		}
		else if (s.structured() != null && s.structured().headline() != null) {
			text = s.structured().headline();
		}
		else {
			text = s.summary();
		}
		return new HomeView.LastSession(text, s.memberName(), s.agent(), s.commit() != null, s.active(),
				s.lastEventAt());
	}

}
