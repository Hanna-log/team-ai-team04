package dev.teamai.board;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.teamai.board.WorkingNowView.CardRef;
import dev.teamai.board.WorkingNowView.Entry;
import dev.teamai.board.WorkingNowView.FileItem;
import dev.teamai.board.WorkingNowView.FileRow;
import dev.teamai.board.WorkingNowView.Lookup;
import dev.teamai.board.WorkingNowView.Worker;
import dev.teamai.session.ActiveWork;
import dev.teamai.team.MemberInfo;

/** 모은 세션·직접 작업·진행 중 카드로 '지금 작업 중' 목록을 만든다. 경로 맞추기는 {@link PathPatterns} 규칙을 쓴다. */
final class WorkingNowAssembler {

	private WorkingNowAssembler() {
	}

	/** 진행 중 카드 하나의 예정 범위. */
	record ScopeCard(CardRef card, UUID assigneeId, List<String> scope, java.time.Instant updatedAt) {
	}

	/** 만드는 중인 작업 하나. */
	private static final class Draft {

		final UUID memberId;

		final String kind;

		final String agent;

		CardRef card;

		final List<String> changed;

		final List<String> planned = new ArrayList<>();

		final java.time.Instant lastActiveAt;

		String source;

		Draft(UUID memberId, String kind, String agent, CardRef card, List<String> changed,
				java.time.Instant lastActiveAt) {
			this.memberId = memberId;
			this.kind = kind;
			this.agent = agent;
			this.card = card;
			this.changed = changed;
			this.lastActiveAt = lastActiveAt;
		}

	}

	static WorkingNowView assemble(Map<UUID, MemberInfo> members, List<ActiveWork> active, Map<UUID, CardRef> sessionCards,
			List<ScopeCard> scopeCards, String lookupPath) {
		List<Draft> drafts = new ArrayList<>();
		for (ActiveWork w : active) {
			if (!members.containsKey(w.memberId())) {
				continue;
			}
			List<String> changed = w.files().stream().map(PathPatterns::normalize).filter(f -> !f.isEmpty()).distinct()
				.toList();
			Draft draft = new Draft(w.memberId(), w.humanWork() ? WorkingNowView.HUMAN_WORK : WorkingNowView.AI_SESSION,
					w.agent(), w.cardId() == null ? null : sessionCards.get(w.cardId()), changed, w.lastActiveAt());
			draft.source = w.humanWork() ? w.source() : null;
			drafts.add(draft);
		}
		for (ScopeCard sc : scopeCards) {
			if (sc.scope().isEmpty() || !members.containsKey(sc.assigneeId())) {
				continue;
			}
			Draft target = drafts.stream()
				.filter(d -> d.memberId.equals(sc.assigneeId()) && d.card != null && d.card.id().equals(sc.card().id()))
				.findFirst()
				.or(() -> drafts.stream()
					.filter(d -> d.memberId.equals(sc.assigneeId()) && d.kind.equals(WorkingNowView.HUMAN_WORK)
							&& d.card == null)
					.findFirst())
				.orElse(null);
			if (target == null) {
				target = new Draft(sc.assigneeId(), WorkingNowView.CARD_SCOPE, null, sc.card(), List.of(), sc.updatedAt());
				drafts.add(target);
			}
			target.card = sc.card();
			for (String p : sc.scope()) {
				String n = PathPatterns.normalize(p);
				if (!n.isEmpty() && !target.planned.contains(n) && !target.changed.contains(n)) {
					target.planned.add(n);
				}
			}
		}
		drafts.sort(Comparator.comparing((Draft d) -> d.lastActiveAt).reversed());

		List<Entry> entries = new ArrayList<>();
		Map<String, List<Worker>> changedRows = new LinkedHashMap<>();
		Map<String, List<Worker>> plannedRows = new LinkedHashMap<>();
		Set<String> overlapChanged = new HashSet<>();
		Set<String> overlapPlanned = new HashSet<>();
		for (Draft d : drafts) {
			List<FileItem> items = new ArrayList<>();
			for (String f : d.changed) {
				boolean overlap = changedOverlaps(drafts, d.memberId, f);
				items.add(new FileItem(f, false, overlap));
				changedRows.computeIfAbsent(f, k -> new ArrayList<>()).add(worker(members, d, false));
				if (overlap) {
					overlapChanged.add(f);
				}
			}
			for (String p : d.planned) {
				boolean overlap = plannedOverlaps(drafts, d.memberId, p);
				items.add(new FileItem(p, true, overlap));
				plannedRows.computeIfAbsent(p, k -> new ArrayList<>()).add(worker(members, d, true));
				if (overlap) {
					overlapPlanned.add(p);
				}
			}
			entries.add(new Entry(d.memberId, members.get(d.memberId).name(), d.kind, d.agent, d.card, items,
					d.lastActiveAt, d.source));
		}
		List<FileRow> rows = new ArrayList<>();
		changedRows.forEach((path, workers) -> rows.add(new FileRow(path, false, overlapChanged.contains(path), workers)));
		plannedRows.forEach((path, workers) -> rows.add(new FileRow(path, true, overlapPlanned.contains(path), workers)));
		rows.sort(Comparator.comparing(FileRow::overlap).reversed().thenComparing(FileRow::path));
		return new WorkingNowView(entries, rows, lookup(members, drafts, lookupPath));
	}

	private static Lookup lookup(Map<UUID, MemberInfo> members, List<Draft> drafts, String raw) {
		String path = PathPatterns.normalize(raw);
		if (path.isEmpty()) {
			return null;
		}
		List<Worker> workers = new ArrayList<>();
		for (Draft d : drafts) {
			if (d.changed.contains(path)) {
				workers.add(worker(members, d, false));
			}
			else if (PathPatterns.matchesAny(d.planned, path)) {
				workers.add(worker(members, d, true));
			}
		}
		return new Lookup(path, workers);
	}

	private static boolean changedOverlaps(List<Draft> drafts, UUID memberId, String file) {
		if (PathPatterns.isIgnoredForOverlap(file)) {
			return false;
		}
		return drafts.stream()
			.filter(o -> !o.memberId.equals(memberId))
			.anyMatch(o -> o.changed.contains(file) || PathPatterns.matchesAny(o.planned, file));
	}

	private static boolean plannedOverlaps(List<Draft> drafts, UUID memberId, String pattern) {
		if (PathPatterns.isIgnoredForOverlap(pattern)) {
			return false;
		}
		return drafts.stream()
			.filter(o -> !o.memberId.equals(memberId))
			.anyMatch(o -> o.planned.contains(pattern) || o.changed.stream().anyMatch(f -> PathPatterns.matches(pattern, f)));
	}

	private static Worker worker(Map<UUID, MemberInfo> members, Draft d, boolean planned) {
		return new Worker(d.memberId, members.get(d.memberId).name(), d.kind, d.agent, d.card, planned, d.lastActiveAt);
	}

	static Map<UUID, CardRef> refs(List<CardRef> cards) {
		Map<UUID, CardRef> map = new HashMap<>();
		cards.forEach(c -> map.put(c.id(), c));
		return map;
	}

}
