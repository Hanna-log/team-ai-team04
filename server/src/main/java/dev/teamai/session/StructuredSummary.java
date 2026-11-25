package dev.teamai.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import dev.teamai.common.SecretMasker;

/**
 * 정해진 칸 세션 요약(AI가 쓰는 칸). 쓸 내용이 없는 칸은 {@code null}이거나 빈 목록이다.
 * 카드·바뀐 파일·테스트·걸린 시간·에이전트는 기록에서 계산하므로 여기 없다.
 * @param headline 한 줄 요약(60자 이내).
 * @param status {@code done}(완료) · {@code in_progress}(진행 중) · {@code blocked}(막힘) 중 하나.
 * @param done 한 일(최대 3개).
 * @param decisions 결정과 이유(최대 2개).
 * @param headsUp 팀원이 알아야 할 것(최대 2개).
 * @param remaining 남은 일·막힌 점(최대 3개).
 */
public record StructuredSummary(String headline, String status, List<String> done, List<String> decisions,
		List<String> headsUp, List<String> remaining) {

	public static final int HEADLINE_MAX = 60;

	public static final int ITEM_MAX = 80;

	public static final Set<String> STATUSES = Set.of("done", "in_progress", "blocked");

	/** 비밀을 가리고, 상태 값을 확인하고, 개수·길이 제한을 넘으면 자른다. 남는 칸이 없으면 {@code null}. */
	public static StructuredSummary sanitize(StructuredSummary raw) {
		if (raw == null) {
			return null;
		}
		String headline = clip(raw.headline(), HEADLINE_MAX);
		String status = raw.status() != null && STATUSES.contains(raw.status().strip()) ? raw.status().strip() : null;
		StructuredSummary s = new StructuredSummary(headline, status, items(raw.done(), 3), items(raw.decisions(), 2),
				items(raw.headsUp(), 2), items(raw.remaining(), 3));
		return s.isEmpty() ? null : s;
	}

	boolean isEmpty() {
		return headline == null && status == null && done.isEmpty() && decisions.isEmpty() && headsUp.isEmpty()
				&& remaining.isEmpty();
	}

	/** 자유 문장 요약만 읽는 곳(매일 요약·인수인계 글)을 위한 글 모양. */
	public String toText() {
		List<String> lines = new ArrayList<>();
		if (headline != null) {
			lines.add(headline);
		}
		section(lines, "한 일", done);
		section(lines, "결정과 이유", decisions);
		section(lines, "팀원이 알아야 할 것", headsUp);
		section(lines, "남은 일", remaining);
		return String.join("\n", lines);
	}

	private static void section(List<String> lines, String title, List<String> items) {
		if (!items.isEmpty()) {
			lines.add(title + ": " + String.join(" / ", items));
		}
	}

	private static List<String> items(List<String> values, int max) {
		if (values == null) {
			return List.of();
		}
		return values.stream().map(v -> clip(v, ITEM_MAX)).filter(Objects::nonNull).limit(max).toList();
	}

	private static String clip(String value, int max) {
		if (value == null) {
			return null;
		}
		String line = SecretMasker.mask(value.replaceAll("\\s+", " ").strip());
		if (line.isEmpty()) {
			return null;
		}
		return line.codePointCount(0, line.length()) <= max ? line
				: line.substring(0, line.offsetByCodePoints(0, max - 1)) + "…";
	}

}
