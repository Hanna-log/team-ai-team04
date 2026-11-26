package dev.teamai.intellij.core;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * 편집된 파일 경로를 모아 1분에 한 번만 내보낸다. 편집이 없으면 내보내지 않는다. 내보낸 뒤에도 계속 편집 중인 파일은 다음 편집이 와야 다시
 * 모인다(서버는 몇 분 뒤 스스로 뺀다).
 */
public final class EditBatcher {

	public static final Duration INTERVAL = Duration.ofMinutes(1);

	private final Set<String> pending = new TreeSet<>();

	private Instant lastSent = Instant.EPOCH;

	public synchronized void edited(String repoRelativePath) {
		if (repoRelativePath != null && !repoRelativePath.isBlank()) {
			pending.add(repoRelativePath);
		}
	}

	/** 보낼 때가 됐고 모인 편집이 있으면 그 경로들을 꺼낸다. */
	public synchronized Optional<List<String>> drain(Instant now) {
		if (pending.isEmpty() || Duration.between(lastSent, now).compareTo(INTERVAL) < 0) {
			return Optional.empty();
		}
		List<String> files = List.copyOf(pending);
		pending.clear();
		lastSent = now;
		return Optional.of(files);
	}

	/** 보내기에 실패하면 다음 차례에 다시 보낸다. */
	public synchronized void retry(List<String> files) {
		pending.addAll(files);
		lastSent = Instant.EPOCH;
	}

}
