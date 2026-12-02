package dev.teamai.digest;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.teamai.board.BoardDigest;
import dev.teamai.board.CardStatus;
import dev.teamai.rules.RuleViews;
import dev.teamai.session.SessionViews;
import dev.teamai.session.StructuredSummary;

/** 이미 저장된 요약·카드·겹침 기록만으로 디스코드 메시지를 만든다. 프롬프트 원문은 입력에 없다. */
public final class DigestComposer {

	/** 디스코드 메시지 글자 제한. */
	public static final int DISCORD_LIMIT = 2000;

	static final int MAX_FILES = 3;

	private DigestComposer() {
	}

	/** 기록이 하나도 없으면 빈 목록(보내지 않음). 있으면 2000자 이하 조각들. */
	public static List<String> compose(String teamName, LocalDate date, List<SessionViews.Item> sessions,
			List<BoardDigest.CardMove> moves, List<BoardDigest.OverlapNote> overlaps) {
		return compose(teamName, date, sessions, moves, overlaps, List.of());
	}

	/** {@code ruleChanges}는 승인 대기 중인 공용 규칙 변경이다. 있으면 '주의' 칸 맨 위에 들어간다. */
	public static List<String> compose(String teamName, LocalDate date, List<SessionViews.Item> sessions,
			List<BoardDigest.CardMove> moves, List<BoardDigest.OverlapNote> overlaps,
			List<RuleViews.PendingChange> ruleChanges) {
		return compose(teamName, date, sessions, moves, overlaps, ruleChanges, BoardDigest.ReviewCount.NONE);
	}

	/** {@code reviewCount}는 지난 24시간에 받은 PR 리뷰 수다. 있으면 '카드 이동' 뒤 'PR 리뷰' 한 줄이 들어간다. */
	public static List<String> compose(String teamName, LocalDate date, List<SessionViews.Item> sessions,
			List<BoardDigest.CardMove> moves, List<BoardDigest.OverlapNote> overlaps,
			List<RuleViews.PendingChange> ruleChanges, BoardDigest.ReviewCount reviewCount) {
		return compose(teamName, date, sessions, moves, overlaps, ruleChanges, reviewCount, Set.of());
	}

	/**
	 * {@code leftMemberIds}는 내보낸 팀원('나간 팀원')이다. 지난 24시간 기록은 남기되 이름 뒤에 '(나간 팀원)'을 붙이고, 같은 이름으로 다시 들어온 새 팀원과
	 * 섞이지 않게 팀원 아이디로 묶는다(ui/02).
	 */
	public static List<String> compose(String teamName, LocalDate date, List<SessionViews.Item> sessions,
			List<BoardDigest.CardMove> moves, List<BoardDigest.OverlapNote> overlaps,
			List<RuleViews.PendingChange> ruleChanges, BoardDigest.ReviewCount reviewCount, Set<UUID> leftMemberIds) {
		boolean anyReview = reviewCount != null && reviewCount.reviews() > 0;
		if (sessions.isEmpty() && moves.isEmpty() && overlaps.isEmpty() && ruleChanges.isEmpty() && !anyReview) {
			return List.of();
		}
		List<String> lines = new ArrayList<>();
		lines.add("**📋 " + teamName + " 매일 진행 요약 · " + date + "** (지난 24시간)");
		List<String> headsUp = new ArrayList<>();
		if (!sessions.isEmpty()) {
			lines.add("");
			lines.add("**팀원별**");
			Map<Object, List<SessionViews.Item>> byMember = new LinkedHashMap<>();
			// 지금 팀원 이름은 팀 안에서 하나뿐이라 이름으로, 나간 팀원은 아이디로 묶는다.
			sessions.forEach(s -> byMember
				.computeIfAbsent(s.memberId() != null && leftMemberIds.contains(s.memberId()) ? s.memberId()
						: s.memberName(), k -> new ArrayList<>())
				.add(s));
			byMember.values().forEach(list -> {
				SessionViews.Item first = list.getFirst();
				String member = first.memberName()
						+ (first.memberId() != null && leftMemberIds.contains(first.memberId()) ? " (나간 팀원)" : "");
				lines.add("__" + member + "__");
				List<SessionViews.Item> commits = list.stream().filter(SessionViews.Item::human).toList();
				if (!commits.isEmpty()) {
					lines.add(humanWorkLine(commits));
				}
				for (SessionViews.Item s : list) {
					if (s.human()) {
						continue;
					}
					StructuredSummary st = s.structured();
					if (st != null) {
						String head = st.headline() != null ? st.headline() : "(한 줄 요약 없음)";
						lines.add("- " + head + (st.status() != null ? " · " + statusLabel(st.status()) : ""));
						if (!st.remaining().isEmpty()) {
							lines.add("  남은 일: " + String.join(" / ", st.remaining()));
						}
						st.headsUp().forEach(h -> headsUp.add(member + ": " + h));
					}
					else {
						lines.add("- " + firstLine(s.summary()));
					}
				}
			});
		}
		if (!moves.isEmpty()) {
			lines.add("");
			lines.add("**카드 이동**");
			moves.forEach(m -> lines
				.add("- #" + m.number() + " " + m.title() + ": " + cardLabel(m.from()) + " → " + cardLabel(m.to())));
		}
		if (anyReview) {
			lines.add("");
			lines.add("**PR 리뷰**");
			lines.add("- 받은 리뷰 " + reviewCount.reviews() + "개, 수정 요청 " + reviewCount.changesRequested() + "개");
		}
		if (!overlaps.isEmpty() || !headsUp.isEmpty() || !ruleChanges.isEmpty()) {
			lines.add("");
			lines.add("**주의**");
			ruleChanges.forEach(r -> lines.add("- 🛡️ "
					+ (r.suspicious() ? "숨은 지시 의심: " : "규칙 변경 승인 대기: ") + r.path() + " v" + r.versionNo() + " ("
					+ (r.memberName() != null ? r.memberName() : "알 수 없음") + ")"
					+ (r.suspicious() ? " — " + r.findings().size() + "곳, 첫 줄 " + r.findings().getFirst().line() : "")));
			overlaps.forEach(o -> lines.add("- ⚠️ 겹침: " + o.sourceMember() + " ↔ " + o.targetMember()
					+ (o.humanWork() ? "(직접 작업)" : "") + " #" + o.cardNumber() + " " + o.cardTitle() + files(o.files())));
			headsUp.forEach(h -> lines.add("- 📢 " + h));
		}
		return split(lines, DISCORD_LIMIT);
	}

	/** 줄 단위로 {@code limit}자 이하 조각으로 나눈다. 한 줄이 너무 길면 그 줄도 자른다. */
	public static List<String> split(List<String> lines, int limit) {
		List<String> parts = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (String raw : lines) {
			String line = raw;
			while (line.length() > limit) {
				flush(parts, cur);
				parts.add(line.substring(0, limit));
				line = line.substring(limit);
			}
			if (cur.length() > 0 && cur.length() + 1 + line.length() > limit) {
				flush(parts, cur);
			}
			if (cur.length() > 0) {
				cur.append('\n');
			}
			cur.append(line);
		}
		flush(parts, cur);
		return parts;
	}

	private static void flush(List<String> parts, StringBuilder cur) {
		if (!cur.toString().isBlank()) {
			parts.add(cur.toString().strip());
		}
		cur.setLength(0);
	}

	static final int MAX_COMMIT_MESSAGES = 3;

	/** 직접 작업 커밋 묶음 한 줄: 커밋 수, 바뀐 파일 수(겹치지 않게), 최근 커밋 메시지 몇 줄. */
	static String humanWorkLine(List<SessionViews.Item> commits) {
		long files = commits.stream().flatMap(c -> c.changedFiles().stream()).distinct().count();
		List<String> messages = commits.stream()
			.map(c -> c.commit().message() == null || c.commit().message().isBlank() ? "(메시지 없음)"
					: c.commit().message())
			.limit(MAX_COMMIT_MESSAGES)
			.toList();
		String more = commits.size() > MAX_COMMIT_MESSAGES ? " 외 " + (commits.size() - MAX_COMMIT_MESSAGES) + "개" : "";
		return "- 직접 작업: 커밋 " + commits.size() + "개, 파일 " + files + "개 — " + String.join(" / ", messages) + more;
	}

	private static String firstLine(String summary) {
		if (summary == null || summary.isBlank()) {
			return "(요약 없음)";
		}
		return summary.strip().lines().findFirst().orElse("").strip();
	}

	private static String files(List<String> files) {
		if (files.isEmpty()) {
			return "";
		}
		String shown = String.join(", ", files.subList(0, Math.min(MAX_FILES, files.size())));
		return " (" + shown + (files.size() > MAX_FILES ? " 외 " + (files.size() - MAX_FILES) + "개" : "") + ")";
	}

	static String statusLabel(String status) {
		return switch (status) {
			case "done" -> "완료";
			case "in_progress" -> "진행 중";
			case "blocked" -> "막힘";
			default -> status;
		};
	}

	static String cardLabel(CardStatus status) {
		return switch (status) {
			case TODO -> "할 일";
			case IN_PROGRESS -> "진행 중";
			case IN_REVIEW -> "리뷰 중";
			case DONE -> "완료";
		};
	}

}
