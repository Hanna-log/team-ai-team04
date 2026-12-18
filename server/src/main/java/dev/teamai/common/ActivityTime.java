package dev.teamai.common;

import java.time.Duration;
import java.time.Instant;

/**
 * 다른 팀원과 팀 키에 내려 보내는 활동 시각을 한국 시간 날짜로 묶는다(본인 화면은 그대로). 언제 시작해 언제 끝냈는지 보이면 감시로
 * 느껴지기 때문이다. 웹은 한국 시간 자정 값을 받으면 날짜만 보여 준다.
 */
public final class ActivityTime {

	/** 다른 팀원에게 보여 주는 단위: 하루(분). */
	public static final int DAY_MINUTES = 24 * 60;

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
