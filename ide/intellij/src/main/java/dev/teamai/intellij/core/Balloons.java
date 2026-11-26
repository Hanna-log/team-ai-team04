package dev.teamai.intellij.core;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 고치기 시작할 때 띄우는 풍선 알림 판단. 받아 둔 '지금 작업 중' 목록만 보고 서버에 묻지 않는다. 같은 파일은 이 객체가 살아 있는
 * 동안(IntelliJ를 켜 둔 동안) 한 번만 띄운다.
 */
public final class Balloons {

	/** 풍선 하나. {@code planned}이면 카드 예정 범위로만 걸린 것이다. */
	public record Balloon(String text, boolean planned) {
	}

	private final Set<String> shown = ConcurrentHashMap.newKeySet();

	/**
	 * 파일 {@code rel}을 처음 고칠 때 부른다. 띄울 풍선이 있으면 돌려주고 그 파일은 다시 띄우지 않는다. 겹치는 사람이 없으면 빈 값이고 그
	 * 파일은 나중에 다시 볼 수 있다.
	 */
	public Optional<Balloon> firstEdit(String rel, WorkingNow view, String myMemberId, boolean muted) {
		if (muted || view == null || rel == null || shown.contains(rel)) {
			return Optional.empty();
		}
		Optional<Balloon> b = decide(rel, view, myMemberId);
		b.ifPresent(x -> shown.add(rel));
		return b;
	}

	static Optional<Balloon> decide(String rel, WorkingNow view, String me) {
		String file = rel.substring(rel.lastIndexOf('/') + 1);
		List<WorkingNow.Worker> exact = others(view.files()
			.stream()
			.filter(r -> !r.planned() && rel.equals(r.path()))
			.flatMap(r -> r.workers().stream())
			.filter(w -> !w.planned())
			.toList(), me);
		if (!exact.isEmpty()) {
			WorkingNow.Worker top = exact.get(0);
			StringBuilder b = new StringBuilder("겹치는 파일을 고치기 시작했어요. ").append(file).append("는 ");
			if (top.agent() != null) {
				b.append(top.memberName()).append("의 AI가 ");
				if (top.card() != null) {
					b.append('#').append(top.card().number()).append(' ').append(top.card().title()).append(" 카드로 ");
				}
				b.append("작업 중이에요.");
			}
			else {
				b.append(Texts.subject(top.memberName())).append(" 직접 고치고 있어요.");
			}
			return Optional.of(new Balloon(b.append(more(exact)).toString(), false));
		}
		List<WorkingNow.Worker> scoped = others(view.files()
			.stream()
			.filter(r -> r.planned() && r.path() != null && glob(r.path()).matcher(rel).matches())
			.flatMap(r -> r.workers().stream())
			.toList(), me);
		if (scoped.isEmpty()) {
			return Optional.empty();
		}
		WorkingNow.Worker top = scoped.get(0);
		String card = top.card() == null ? "" : " #" + top.card().number() + ' ' + top.card().title();
		return Optional.of(new Balloon("다른 팀원의 카드 범위에 있는 파일을 고치기 시작했어요. " + file + "는 " + top.memberName()
				+ "의" + card + " 카드 범위에 들어 있어요." + more(scoped), true));
	}

	private static List<WorkingNow.Worker> others(List<WorkingNow.Worker> workers, String me) {
		return workers.stream()
			.filter(w -> w.memberId() != null && !w.memberId().equals(me))
			.sorted(Comparator.comparing((WorkingNow.Worker w) -> w.lastActiveAt() == null ? java.time.Instant.EPOCH
					: w.lastActiveAt())
				.reversed())
			.toList();
	}

	private static String more(List<WorkingNow.Worker> workers) {
		long people = workers.stream().map(WorkingNow.Worker::memberId).distinct().count();
		return people > 1 ? " (외 " + (people - 1) + "명)" : "";
	}

	/** {@code **}는 여러 폴더, {@code *}는 한 폴더 안 글자. 와일드카드가 없으면 그 경로 또는 그 폴더 아래. */
	static Pattern glob(String pattern) {
		StringBuilder re = new StringBuilder();
		for (int i = 0; i < pattern.length(); i++) {
			char c = pattern.charAt(i);
			if (c == '*' && i + 1 < pattern.length() && pattern.charAt(i + 1) == '*') {
				re.append(".*");
				i++;
			}
			else if (c == '*') {
				re.append("[^/]*");
			}
			else {
				re.append(Pattern.quote(String.valueOf(c)));
			}
		}
		if (!pattern.contains("*")) {
			re.append("(/.*)?");
		}
		return Pattern.compile(re.toString());
	}

}
