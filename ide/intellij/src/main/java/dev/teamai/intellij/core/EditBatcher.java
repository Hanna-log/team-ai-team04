package dev.teamai.intellij.core;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

/**
 * 편집된 파일 경로를 모아 1분에 한 번만 내보낸다. 편집이 없으면 내보내지 않는다. 내보낸 뒤에도 계속 편집 중인 파일은 다음 편집이 와야 다시
 * 모인다(서버는 몇 분 뒤 스스로 뺀다).
 * <p>
 * 서버는 보고 하나로 팀원의 '편집 중' 스냅숏을 통째로 바꾸고 한 보고에 경로를 {@value #MAX_FILES}개까지만 받는다. 나눠 보내면 뒤 보고가 앞
 * 보고를 덮으므로 나누지 않고, 넘치면 가장 오래전에 고친 경로부터 뺀다.
 */
public final class EditBatcher {

	public static final Duration INTERVAL = Duration.ofMinutes(1);

	/** 서버 {@code IncomingEvent.changedFiles}의 개수 한도. */
	public static final int MAX_FILES = 500;

	/** 서버 {@code IncomingEvent.changedFiles} 항목 하나의 길이 한도. */
	public static final int MAX_PATH_LENGTH = 4000;

	/** 고친 순서(오래된 것 먼저). 같은 경로를 다시 고치면 맨 뒤로 간다. */
	private final LinkedHashSet<String> pending = new LinkedHashSet<>();

	private Instant lastSent = Instant.EPOCH;

	/** 보내기. 서버가 영구히 거절하면 {@link TeamAiClient.Rejected}를 던진다. */
	@FunctionalInterface
	public interface Sender {

		void send(List<String> files) throws IOException;

	}

	public synchronized void edited(String repoRelativePath) {
		if (repoRelativePath == null || repoRelativePath.isBlank() || repoRelativePath.length() > MAX_PATH_LENGTH) {
			return;
		}
		pending.remove(repoRelativePath);
		pending.add(repoRelativePath);
		trim();
	}

	/** 보낼 때가 됐고 모인 편집이 있으면 그 경로들을 정렬해 꺼낸다(많아야 {@value #MAX_FILES}개). */
	public synchronized Optional<List<String>> drain(Instant now) {
		if (pending.isEmpty() || Duration.between(lastSent, now).compareTo(INTERVAL) < 0) {
			return Optional.empty();
		}
		List<String> files = pending.stream().sorted().toList();
		pending.clear();
		lastSent = now;
		return Optional.of(files);
	}

	/** 보내기에 잠깐 실패하면 다음 차례에 다시 보낸다. 그 사이 새로 고친 경로가 더 최근이므로 한도가 넘치면 되돌린 경로부터 빠진다. */
	public synchronized void retry(List<String> files) {
		List<String> newer = new ArrayList<>(pending);
		pending.clear();
		files.forEach(pending::add);
		newer.forEach(f -> {
			pending.remove(f);
			pending.add(f);
		});
		trim();
		lastSent = Instant.EPOCH;
	}

	/**
	 * 때가 됐으면 모인 경로를 보낸다. 서버가 영구히 거절(4xx)하면 그 묶음은 버려 다음 편집 보고가 막히지 않게 하고, 연결 실패·5xx 같은 일시
	 * 실패만 다시 보낸다.
	 */
	public void flush(Instant now, Sender sender) {
		Optional<List<String>> drained = drain(now);
		if (drained.isEmpty()) {
			return;
		}
		List<String> files = drained.get();
		try {
			sender.send(files);
		}
		catch (TeamAiClient.Rejected e) {
			// 같은 묶음을 다시 보내도 또 거절되므로 버린다.
		}
		catch (IOException | RuntimeException e) {
			retry(files);
		}
	}

	private void trim() {
		Iterator<String> oldest = pending.iterator();
		while (pending.size() > MAX_FILES) {
			oldest.next();
			oldest.remove();
		}
	}

}
