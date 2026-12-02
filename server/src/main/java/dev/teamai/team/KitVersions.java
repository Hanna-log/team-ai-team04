package dev.teamai.team;

import java.util.regex.Pattern;

/** 키트 버전(`.teamai/VERSION`, 예: {@code 2026.12.01}) 비교. 숫자 칸을 앞에서부터 견준다. */
public final class KitVersions {

	private static final Pattern SHAPE = Pattern.compile("[0-9A-Za-z.+-]{1,30}");

	private KitVersions() {
	}

	/** 모양이 맞으면 다듬은 값, 아니면 {@code null}(옛 키트처럼 다룬다). */
	public static String clean(String raw) {
		if (raw == null) {
			return null;
		}
		String v = raw.strip();
		return SHAPE.matcher(v).matches() ? v : null;
	}

	/** {@code mine}이 {@code latest}보다 낮으면 참. {@code mine}이 없으면(옛 키트) 낮다고 본다. */
	public static boolean isOlder(String mine, String latest) {
		if (latest == null || latest.isBlank()) {
			return false;
		}
		if (mine == null || mine.isBlank()) {
			return true;
		}
		long[] a = numbers(mine);
		long[] b = numbers(latest);
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			long x = i < a.length ? a[i] : 0;
			long y = i < b.length ? b[i] : 0;
			if (x != y) {
				return x < y;
			}
		}
		return false;
	}

	private static long[] numbers(String v) {
		String[] parts = v.split("[^0-9]+");
		return java.util.Arrays.stream(parts).filter(p -> !p.isEmpty()).mapToLong(p -> {
			try {
				return Long.parseLong(p.length() > 12 ? p.substring(0, 12) : p);
			}
			catch (NumberFormatException e) {
				return 0;
			}
		}).toArray();
	}

}
