package dev.teamai.intellij.core;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 경고 띠와 상태 표시줄 문구. 내 작업은 빼고, 정확한 파일과 카드 예정 범위를 구분한다. */
public final class Texts {

	public static final String DISCONNECTED = "team-ai · 연결 안 됨";

	private Texts() {
	}

	/** 경고 띠 하나. {@code planned}이면 카드 범위로만 걸린 것이다. */
	public record Banner(String text, boolean planned) {
	}

	/**
	 * 연 파일의 경로 검색 결과로 띠 문구를 만든다. 다른 팀원이 없으면 빈 값. 정확한 파일 작업이 있으면 범위보다 먼저, 같은 종류면 최근 것을
	 * 대표로 보이고 나머지는 "외 N명"으로 붙인다.
	 */
	public static Optional<Banner> banner(List<WorkingNow.Worker> workers, String myMemberId, Instant now) {
		List<WorkingNow.Worker> others = workers.stream()
			.filter(w -> w.memberId() != null && !w.memberId().equals(myMemberId))
			.sorted(Comparator.comparing(WorkingNow.Worker::planned)
				.thenComparing(w -> w.lastActiveAt() == null ? Instant.EPOCH : w.lastActiveAt(),
						Comparator.reverseOrder()))
			.toList();
		if (others.isEmpty()) {
			return Optional.empty();
		}
		WorkingNow.Worker top = others.get(0);
		Set<String> people = new HashSet<>();
		others.forEach(w -> people.add(w.memberId()));
		String more = people.size() > 1 ? " · 외 " + (people.size() - 1) + "명" : "";
		if (top.planned()) {
			String card = top.card() == null ? "" : " #" + top.card().number();
			return Optional.of(new Banner(top.memberName() + "의" + card + " 카드 범위에 포함된 파일이에요" + more, true));
		}
		StringBuilder b = new StringBuilder(subject(top.memberName())).append(" 이 파일을 지금 고치고 있어요");
		b.append(" · ").append(method(top));
		if (top.card() != null) {
			b.append(" · #").append(top.card().number()).append(' ').append(top.card().title());
		}
		if (top.lastActiveAt() != null) {
			b.append(" · ").append(ago(top.lastActiveAt(), now));
		}
		return Optional.of(new Banner(b.append(more).toString(), false));
	}

	/** "team-ai · 작업 중 N명 · 겹침 M". 작업 중은 카드 범위만 있는 팀원을 빼고 센다. */
	public static String status(WorkingNow view) {
		long working = view.entries()
			.stream()
			.filter(e -> !WorkingNow.CARD_SCOPE.equals(e.kind()))
			.map(WorkingNow.Entry::memberId)
			.distinct()
			.count();
		return "team-ai · 작업 중 " + working + "명 · 겹침 " + view.overlapFiles();
	}

	static String method(WorkingNow.Worker w) {
		if (w.agent() == null) {
			return "직접 작업";
		}
		return switch (w.agent()) {
			case "claude-code" -> "Claude Code";
			case "codex" -> "Codex";
			case "antigravity" -> "Antigravity";
			default -> w.agent();
		};
	}

	static String ago(Instant at, Instant now) {
		long minutes = Math.max(0, Duration.between(at, now).toMinutes());
		if (minutes < 1) {
			return "방금";
		}
		if (minutes < 60) {
			return minutes + "분 전";
		}
		return (minutes / 60) + "시간 전";
	}

	/** 이름 끝 글자에 받침이 있으면 "이", 없으면 "가". 한글이 아니면 "이(가)". */
	static String subject(String name) {
		if (name == null || name.isEmpty()) {
			return "누군가가";
		}
		char last = name.charAt(name.length() - 1);
		if (last < 0xAC00 || last > 0xD7A3) {
			return name + "이(가)";
		}
		return name + ((last - 0xAC00) % 28 == 0 ? "가" : "이");
	}

}
