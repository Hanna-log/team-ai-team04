package dev.teamai.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.common.ActivityTime;
import dev.teamai.common.ApiException;
import dev.teamai.search.internal.SearchSql;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/**
 * 기록 검색(search/01). 같은 팀의 팀 키와 개인 키가 읽는다. 원문은 서버에 저장된 것(= 원문 공유를 켜고 보낸 것)만 찾는다. 쿼리 수는 결과 수와
 * 상관없이 세 번(기록·팀원·바뀐 파일)이다.
 */
@Service
@Transactional(readOnly = true)
public class SearchService {

	static final int SNIPPET = 140;

	static final int SNIPPET_BEFORE = 40;

	static final int SHOWN_FILES = 3;

	private static final Pattern NEWLINES = Pattern.compile("\\s*\\R\\s*");

	private static final Pattern SPACES = Pattern.compile("[\\t ]{2,}");

	private final SearchSql sql;

	private final TeamService teams;

	SearchService(SearchSql sql, TeamService teams) {
		this.sql = sql;
		this.teams = teams;
	}

	public SearchView search(Caller caller, UUID teamId, SearchQuery q) {
		caller.requireTeam(teamId);
		if (caller.isIntegration()) {
			throw ApiException.forbidden("기록 검색은 팀 키나 개인 키로만 할 수 있습니다.");
		}
		List<SearchSql.Row> rows = sql.find(teamId, q, q.limit() + 1);
		boolean more = rows.size() > q.limit();
		List<SearchSql.Row> page = more ? rows.subList(0, q.limit()) : rows;
		if (page.isEmpty()) {
			return new SearchView(List.of(), null);
		}
		Map<UUID, MemberInfo> members = teams.members(teamId)
			.stream()
			.collect(Collectors.toMap(MemberInfo::id, Function.identity()));
		Map<UUID, List<String>> files = sql.files(page.stream()
			.filter(r -> SearchView.SESSION.equals(r.kind()) || SearchView.COMMIT.equals(r.kind()))
			.map(SearchSql.Row::sessionPk)
			.toList());
		List<SearchView.Hit> hits = new ArrayList<>(page.size());
		for (SearchSql.Row r : page) {
			List<String> sessionFiles = r.sessionPk() == null ? List.of() : files.getOrDefault(r.sessionPk(), List.of());
			hits.add(hit(r, q, members, sessionFiles));
		}
		String next = more ? SearchQuery.next(hits.getLast()) : null;
		return new SearchView(coarsen(caller, teamId, hits), next);
	}

	/** AI 세션·원문·직접 작업 커밋 결과의 시각은 날짜로 묶는다(본인 결과는 그대로, 세션 화면과 같은 규칙). */
	private List<SearchView.Hit> coarsen(Caller caller, UUID teamId, List<SearchView.Hit> hits) {
		Map<UUID, Integer> units = teams.activityUnitMinutes(teamId);
		if (units.isEmpty()) {
			return hits;
		}
		return hits.stream().map(h -> {
			int unit = h.memberId() == null || caller.isMember(h.memberId()) ? 0 : units.getOrDefault(h.memberId(), 0);
			if (unit <= 0 || !(SearchView.SESSION.equals(h.kind()) || SearchView.PROMPT.equals(h.kind())
					|| SearchView.COMMIT.equals(h.kind()))) {
				return h;
			}
			return new SearchView.Hit(h.kind(), h.id(), ActivityTime.floor(h.at(), unit), h.memberId(), h.memberName(),
					h.memberLeft(), h.actor(), h.title(), h.field(), h.snippet(), h.highlights(), h.files(), h.fileCount(),
					h.target());
		}).toList();
	}

	record Field(String name, String text) {
	}

	private static SearchView.Hit hit(SearchSql.Row r, SearchQuery q, Map<UUID, MemberInfo> members,
			List<String> sessionFiles) {
		MemberInfo member = r.memberId() == null ? null : members.get(r.memberId());
		String memberName = r.memberId() == null ? null : member == null ? "(알 수 없음)" : member.name();
		boolean left = member != null && member.removed();
		String kind = SearchSql.REVIEW_LINE.equals(r.kind()) ? SearchView.REVIEW : r.kind();
		String actor = null;
		String title;
		List<Field> fields = new ArrayList<>();
		List<String> paths = List.of();
		int fileCount = 0;
		SearchView.Target target;
		switch (r.kind()) {
			case SearchView.SESSION -> {
				fields.add(new Field("headline", r.f1()));
				fields.add(new Field("done", r.f2()));
				fields.add(new Field("decisions", r.f3()));
				fields.add(new Field("headsUp", r.f4()));
				fields.add(new Field("remaining", r.f5()));
				fields.add(new Field("summary", r.f6()));
				title = firstNonBlank(r.f1(), firstLine(r.f6()));
				paths = sessionFiles;
				fileCount = sessionFiles.size();
				target = new SearchView.Target(r.sessionPk(), r.cardId(), r.cardNumber(), null, null, null);
			}
			case SearchView.COMMIT -> {
				fields.add(new Field("message", r.f6()));
				title = firstLine(r.f6());
				paths = sessionFiles;
				fileCount = sessionFiles.size();
				target = new SearchView.Target(r.sessionPk(), r.cardId(), r.cardNumber(), r.x1(), null, null);
			}
			case SearchView.PROMPT -> {
				fields.add(new Field("prompt", r.f1()));
				title = r.f2();
				target = new SearchView.Target(r.sessionPk(), r.cardId(), r.cardNumber(), null, null, null);
			}
			case SearchView.CARD -> {
				fields.add(new Field("title", r.f1()));
				fields.add(new Field("title", r.f3()));
				fields.add(new Field("description", r.f2()));
				title = r.cardTitle();
				target = new SearchView.Target(null, r.cardId(), r.cardNumber(), null, null, null);
			}
			case SearchView.COMMENT -> {
				fields.add(new Field("comment", r.f1()));
				title = r.cardTitle();
				target = new SearchView.Target(null, r.cardId(), r.cardNumber(), null, null, null);
			}
			case SearchView.REVIEW, SearchSql.REVIEW_LINE -> {
				boolean line = SearchSql.REVIEW_LINE.equals(r.kind());
				fields.add(new Field(line ? "reviewLine" : "review", r.f1()));
				if (line && r.f2() != null) {
					fields.add(new Field("file", r.f2()));
					paths = List.of(r.f2());
					fileCount = 1;
				}
				actor = r.x1();
				title = r.cardTitle();
				target = new SearchView.Target(null, r.cardId(), r.cardNumber(), null, integer(r.x2()), r.x3());
			}
			case SearchView.HANDOFF -> {
				fields.add(new Field("title", r.f1()));
				MemberInfo from = r.x1() == null ? null : members.get(UUID.fromString(r.x1()));
				actor = from == null ? "(알 수 없음)" : from.name();
				title = r.cardTitle();
				target = new SearchView.Target(null, r.cardId(), r.cardNumber(), null, null, null);
			}
			default -> throw new IllegalStateException("알 수 없는 종류: " + r.kind());
		}
		Snippet snippet = snippet(fields, paths, q);
		List<String> shown = shownFiles(paths, q);
		return new SearchView.Hit(kind, r.id(), r.at(), r.memberId(), memberName, left, actor, title, snippet.field(),
				snippet.text(), snippet.highlights(), shown, fileCount, target);
	}

	record Snippet(String field, String text, List<SearchView.Range> highlights) {
	}

	/**
	 * 검색어 낱말이 모두 든 첫 칸(없으면 바뀐 파일)에서 조각을 낸다. 그런 칸이 없을 때만 낱말 하나라도 든 첫 칸을 쓴다(낱말은 칸 여러 개에 나뉘어
	 * 들어 있을 수 있다). 검색어가 없으면 첫 칸을 강조 없이.
	 */
	static Snippet snippet(List<Field> fields, List<String> paths, SearchQuery q) {
		List<Field> filled = fields.stream().filter(f -> f.text() != null && !f.text().isBlank()).toList();
		if (q.hasTerms()) {
			Snippet all = firstMatch(filled, paths, q.terms(), true);
			if (all != null) {
				return all;
			}
			Snippet any = firstMatch(filled, paths, q.terms(), false);
			if (any != null) {
				return any;
			}
		}
		if (filled.isEmpty()) {
			return new Snippet(null, null, List.of());
		}
		Field first = filled.getFirst();
		return cut(first.name(), normalize(first.text()), List.of());
	}

	private static Snippet firstMatch(List<Field> filled, List<String> paths, List<String> terms, boolean all) {
		for (Field f : filled) {
			String text = normalize(f.text());
			if (all ? containsAll(text, terms) : containsAny(text, terms)) {
				return cut(f.name(), text, terms);
			}
		}
		for (String p : paths) {
			if (all ? containsAll(p, terms) : containsAny(p, terms)) {
				return cut("file", p, terms);
			}
		}
		return null;
	}

	/** 일치한 파일 먼저, 그다음 경로 순으로 최대 {@link #SHOWN_FILES}개. */
	private static List<String> shownFiles(List<String> paths, SearchQuery q) {
		if (paths.size() <= SHOWN_FILES && !q.hasTerms() && q.file() == null) {
			return paths;
		}
		Function<String, Integer> rank = p -> {
			boolean byTerm = q.hasTerms() && containsAny(p, q.terms());
			boolean byFile = q.file() != null && !q.fileIsGlob() && indexOfIgnoreCase(p, q.file(), 0) >= 0;
			return byTerm || byFile ? 0 : 1;
		};
		return paths.stream().sorted(Comparator.comparing(rank)).limit(SHOWN_FILES).toList();
	}

	static String normalize(String text) {
		return SPACES.matcher(NEWLINES.matcher(text.strip()).replaceAll(" · ")).replaceAll(" ");
	}

	/** {@code text}에서 첫 일치 앞 {@link #SNIPPET_BEFORE}자부터 {@link #SNIPPET}자 조각과, 조각 안의 모든 일치 위치. */
	private static Snippet cut(String field, String text, List<String> terms) {
		int first = -1;
		int firstEnd = -1;
		for (String t : terms) {
			int at = indexOfIgnoreCase(text, t, 0);
			if (at >= 0 && (first < 0 || at < first)) {
				first = at;
				firstEnd = at + t.length();
			}
		}
		int start = 0;
		int end = text.length();
		if (text.length() > SNIPPET) {
			start = first < 0 ? 0 : Math.max(0, first - SNIPPET_BEFORE);
			end = Math.min(text.length(), Math.max(start + SNIPPET, firstEnd));
			if (end - start < SNIPPET) {
				start = Math.max(0, end - SNIPPET);
			}
			// 이모지 같은 두 칸짜리 글자를 반으로 자르지 않는다.
			if (start > 0 && Character.isLowSurrogate(text.charAt(start))) {
				start--;
			}
			if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) {
				end++;
			}
		}
		String prefix = start > 0 ? "…" : "";
		String body = text.substring(start, end);
		String out = prefix + body + (end < text.length() ? "…" : "");
		List<int[]> found = new ArrayList<>();
		for (String t : terms) {
			int from = 0;
			int at;
			while ((at = indexOfIgnoreCase(body, t, from)) >= 0) {
				found.add(new int[] { at, at + t.length() });
				from = at + t.length();
			}
		}
		found.sort(Comparator.comparingInt((int[] a) -> a[0]));
		List<SearchView.Range> ranges = new ArrayList<>();
		for (int[] f : found) {
			int s = f[0] + prefix.length();
			int e = f[1] + prefix.length();
			if (!ranges.isEmpty() && s <= ranges.getLast().end()) {
				SearchView.Range last = ranges.removeLast();
				ranges.add(new SearchView.Range(last.start(), Math.max(last.end(), e)));
			}
			else {
				ranges.add(new SearchView.Range(s, e));
			}
		}
		return new Snippet(field, out, List.copyOf(ranges));
	}

	private static boolean containsAny(String text, List<String> terms) {
		return terms.stream().anyMatch(t -> indexOfIgnoreCase(text, t, 0) >= 0);
	}

	private static boolean containsAll(String text, List<String> terms) {
		return terms.stream().allMatch(t -> indexOfIgnoreCase(text, t, 0) >= 0);
	}

	/** 대소문자를 가리지 않는 위치 찾기. 글자 수가 바뀌는 소문자 바꾸기를 쓰지 않아 위치가 원문과 같다. */
	static int indexOfIgnoreCase(String text, String term, int from) {
		int max = text.length() - term.length();
		for (int i = Math.max(0, from); i <= max; i++) {
			if (text.regionMatches(true, i, term, 0, term.length())) {
				return i;
			}
		}
		return -1;
	}

	private static String firstNonBlank(String a, String b) {
		return a != null && !a.isBlank() ? a : b;
	}

	private static String firstLine(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		String line = text.strip().lines().findFirst().orElse("");
		return line.length() > 80 ? line.substring(0, 80) + "…" : line;
	}

	private static Integer integer(String raw) {
		try {
			return raw == null ? null : Integer.valueOf(raw);
		}
		catch (NumberFormatException e) {
			return null;
		}
	}

}
