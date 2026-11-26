package dev.teamai.intellij.core;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 프로젝트 트리의 파일 이름 옆 표시. 실제로 바뀌는 파일(진행 중 AI 세션, 편집 중, 최근 직접 작업)만 보이고 카드 예정 범위는 보이지 않는다.
 */
public final class TreeBadges {

	/** 표시 하나. {@code mine}이면 나와 겹치는 파일이라 경고 색으로 보인다. */
	public record Badge(String text, boolean mine) {
	}

	private TreeBadges() {
	}

	/**
	 * @param myEditing 내가 이 IntelliJ에서 고친 파일(서버 응답이 오기 전에도 겹침을 알도록)
	 */
	public static Map<String, Badge> of(WorkingNow view, String myMemberId, Set<String> myEditing) {
		Map<String, Badge> badges = new HashMap<>();
		if (view == null) {
			return Map.of();
		}
		for (WorkingNow.FileRow row : view.files()) {
			if (row.planned() || row.path() == null) {
				continue;
			}
			List<WorkingNow.Worker> actual = row.workers().stream().filter(w -> !w.planned()).toList();
			List<WorkingNow.Worker> others = actual.stream()
				.filter(w -> w.memberId() != null && !w.memberId().equals(myMemberId))
				.sorted(Comparator
					.comparing((WorkingNow.Worker w) -> w.lastActiveAt() == null ? Instant.EPOCH : w.lastActiveAt())
					.reversed())
				.toList();
			if (others.isEmpty()) {
				continue;
			}
			WorkingNow.Worker top = others.get(0);
			long people = others.stream().map(WorkingNow.Worker::memberId).distinct().count();
			String text = people > 1 ? top.memberName() + " 외 " + (people - 1) + "명"
					: top.memberName() + " · " + (top.agent() != null ? "AI" : "직접");
			boolean mine = myEditing.contains(row.path())
					|| actual.stream().anyMatch(w -> w.memberId() != null && w.memberId().equals(myMemberId));
			badges.put(row.path(), new Badge(text, mine));
		}
		return Map.copyOf(badges);
	}

	/** 표시가 달라졌을 때만 트리를 다시 그린다. */
	public static boolean changed(Map<String, Badge> before, Map<String, Badge> after) {
		return !before.equals(after);
	}

}
