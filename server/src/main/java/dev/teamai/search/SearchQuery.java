package dev.teamai.search;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import dev.teamai.common.ApiException;

/**
 * 검사를 마친 검색 조건.
 *
 * @param terms 검색어 낱말(공백으로 나눔, 모두 들어가야 맞음). 비어 있으면 거르기만 한다.
 * @param file 파일 거르기(별표가 없으면 부분 일치, 있으면 {@code *}·{@code **} 모양). 없으면 {@code null}.
 * @param member 사람 거르기(나간 팀원 포함). 없으면 {@code null}.
 * @param kinds 고른 종류. 비어 있으면 모든 종류.
 * @param from 이 때부터(포함). 없으면 {@code null}.
 * @param to 이 때 전까지(포함 안 함). 없으면 {@code null}.
 * @param cursor 앞 쪽 마지막 결과 다음부터. 없으면 {@code null}.
 */
public record SearchQuery(List<String> terms, String file, UUID member, Set<String> kinds, Instant from, Instant to,
		Cursor cursor, int limit) {

	/** 날짜 거르기는 한국 시간 하루 단위다(매일 요약과 같은 기준). */
	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	static final int MAX_QUERY = 200;

	static final int MAX_TERMS = 5;

	static final int MAX_FILE = 500;

	static final int DEFAULT_LIMIT = 20;

	static final int MAX_LIMIT = 50;

	/** 앞 쪽 마지막 결과의 시각과 아이디. 결과는 (시각, 아이디) 내림차순이다. */
	public record Cursor(Instant at, UUID id) {

		String encode() {
			String raw = at.getEpochSecond() + "." + at.getNano() + "." + id;
			return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
		}

		static Cursor decode(String token) {
			try {
				String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
				String[] parts = raw.split("\\.", 3);
				return new Cursor(Instant.ofEpochSecond(Long.parseLong(parts[0]), Long.parseLong(parts[1])),
						UUID.fromString(parts[2]));
			}
			catch (RuntimeException e) {
				throw ApiException.badRequest("cursor가 올바르지 않습니다.");
			}
		}

	}

	public static SearchQuery parse(String q, String file, UUID member, String kind, String from, String to,
			String cursor, Integer limit) {
		String query = q == null ? "" : q.strip();
		if (query.length() > MAX_QUERY) {
			throw ApiException.badRequest("검색어는 " + MAX_QUERY + "자까지 쓸 수 있습니다.");
		}
		List<String> terms = Arrays.stream(query.split("\\s+"))
			.filter(t -> !t.isEmpty())
			.distinct()
			.limit(MAX_TERMS)
			.toList();
		String path = file == null ? null : file.strip().replace('\\', '/');
		if (path != null && path.startsWith("./")) {
			path = path.substring(2);
		}
		if (path != null && path.isEmpty()) {
			path = null;
		}
		if (path != null && path.length() > MAX_FILE) {
			throw ApiException.badRequest("파일 경로는 " + MAX_FILE + "자까지 쓸 수 있습니다.");
		}
		Set<String> kinds = new LinkedHashSet<>();
		if (kind != null && !kind.isBlank()) {
			for (String k : kind.split(",")) {
				String t = k.strip();
				if (t.isEmpty()) {
					continue;
				}
				if (!SearchView.KINDS.contains(t)) {
					throw ApiException.badRequest("알 수 없는 종류입니다: " + t);
				}
				kinds.add(t);
			}
		}
		LocalDate fromDay = date(from, "from");
		LocalDate toDay = date(to, "to");
		Instant fromAt = fromDay == null ? null : fromDay.atStartOfDay(ZONE).toInstant();
		Instant toAt = toDay == null ? null : toDay.plusDays(1).atStartOfDay(ZONE).toInstant();
		if (fromAt != null && toAt != null && !fromAt.isBefore(toAt)) {
			throw ApiException.badRequest("기간의 시작이 끝보다 늦습니다.");
		}
		Cursor after = cursor == null || cursor.isBlank() ? null : Cursor.decode(cursor.strip());
		int size = limit == null ? DEFAULT_LIMIT : Math.clamp(limit, 1, MAX_LIMIT);
		return new SearchQuery(terms, path, member, Set.copyOf(kinds), fromAt, toAt, after, size);
	}

	private static LocalDate date(String raw, String name) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(raw.strip());
		}
		catch (DateTimeParseException e) {
			throw ApiException.badRequest(name + "는 YYYY-MM-DD 날짜여야 합니다.");
		}
	}

	public boolean hasTerms() {
		return !terms.isEmpty();
	}

	/** 이 종류를 찾는가. 원문은 검색어가 있을 때만 찾는다(거르기만 하면 목록이 원문으로 덮이지 않게). */
	public boolean includes(String kind) {
		if (SearchView.PROMPT.equals(kind) && !hasTerms()) {
			return false;
		}
		return kinds.isEmpty() || kinds.contains(kind);
	}

	/** 낱말마다 {@code ILIKE} 모양({@code %낱말%}). {@code \}·{@code %}·{@code _}는 글자 그대로 찾는다. */
	public List<String> likePatterns() {
		return terms.stream().map(t -> "%" + escapeLike(t) + "%").toList();
	}

	/** 파일 거르기가 모양(별표)인가. */
	public boolean fileIsGlob() {
		return file != null && file.contains("*");
	}

	/** 별표 없는 파일 거르기의 {@code ILIKE} 모양. */
	public String fileLike() {
		return "%" + escapeLike(file) + "%";
	}

	/**
	 * 별표 파일 거르기의 정규식({@code ~*}): {@code **}는 폴더를 건너 아무 글자, {@code *}·{@code ?}는 한 폴더 안. 경로 어느 폴더에서
	 * 시작해도 맞고(예: {@code auth/**}는 {@code server/src/auth/A.java}에도 맞음) 끝까지 맞아야 한다.
	 */
	public String fileRegex() {
		String p = file.startsWith("/") ? file.substring(1) : file;
		StringBuilder re = new StringBuilder("(^|/)");
		for (int i = 0; i < p.length(); i++) {
			char c = p.charAt(i);
			if (c == '*' && i + 1 < p.length() && p.charAt(i + 1) == '*') {
				if (i + 2 < p.length() && p.charAt(i + 2) == '/') {
					re.append("(.*/)?");
					i += 2;
				}
				else {
					re.append(".*");
					i += 1;
				}
			}
			else if (c == '*') {
				re.append("[^/]*");
			}
			else if (c == '?') {
				re.append("[^/]");
			}
			else if ("\\.+()[]{}^$|".indexOf(c) >= 0) {
				re.append('\\').append(c);
			}
			else {
				re.append(c);
			}
		}
		return re.append('$').toString();
	}

	/**
	 * 카드 예정 범위와 비교할 모양: 거르기 글자 전체를 별표까지 그대로 담은 범위 줄(예: {@code src/auth/**}로 거르면 범위가
	 * {@code src/auth/**}인 카드). 범위 모양끼리 겹치는지는 따지지 않는다. 파일 하나로 거르면 카드에 연결된 세션의 바뀐 파일로 찾는다.
	 */
	public String scopeLike() {
		return "%" + escapeLike(file) + "%";
	}

	static String escapeLike(String raw) {
		return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	/** 다음 쪽 커서. */
	static String next(SearchView.Hit last) {
		return new Cursor(last.at(), last.id()).encode();
	}

}
