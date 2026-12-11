package dev.teamai.common;

import java.time.Duration;
import java.time.Instant;

/**
 * 활동 시각 공개 단위로 시각을 묶는다. 팀원이 내 설정에서 30분·1시간·2시간·3시간을 고르면 다른 팀원과 팀 키에는 그 팀원 세션의 시각을
 * 그 단위의 시작 시각으로 내려 보낸다(본인 화면은 그대로). 구간은 한국 시간 자정 기준으로 나눠 3시간이면 0·3·6…시에 끊긴다.
 */
public final class ActivityTime {

	private static final long KST_OFFSET_SECONDS = Duration.ofHours(9).toSeconds();

	private ActivityTime() {
	}

	/** {@code minutes}가 0 이하이거나 시각이 없으면 그대로 돌려준다. */
	public static Instant floor(Instant at, int minutes) {
		if (at == null || minutes <= 0) {
			return at;
		}
		long unit = minutes * 60L;
		long local = at.getEpochSecond() + KST_OFFSET_SECONDS;
		return Instant.ofEpochSecond(Math.floorDiv(local, unit) * unit - KST_OFFSET_SECONDS);
	}

}
