package dev.teamai.rules;

import java.util.ArrayList;
import java.util.List;

/** 줄 단위 차이(LCS). 너무 큰 파일은 통째로 지움·추가로 보인다. */
public final class LineDiff {

	static final int MAX_LINES = 3000;

	private LineDiff() {
	}

	public static List<RuleViews.DiffLine> diff(String before, String after) {
		String[] a = lines(before);
		String[] b = lines(after);
		List<RuleViews.DiffLine> out = new ArrayList<>();
		if ((long) a.length * b.length > (long) MAX_LINES * MAX_LINES / 4) {
			for (String l : a) {
				out.add(new RuleViews.DiffLine("del", l));
			}
			for (String l : b) {
				out.add(new RuleViews.DiffLine("add", l));
			}
			return out;
		}
		int[][] lcs = new int[a.length + 1][b.length + 1];
		for (int i = a.length - 1; i >= 0; i--) {
			for (int j = b.length - 1; j >= 0; j--) {
				lcs[i][j] = a[i].equals(b[j]) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
			}
		}
		int i = 0;
		int j = 0;
		while (i < a.length && j < b.length) {
			if (a[i].equals(b[j])) {
				out.add(new RuleViews.DiffLine("same", a[i]));
				i++;
				j++;
			}
			else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
				out.add(new RuleViews.DiffLine("del", a[i++]));
			}
			else {
				out.add(new RuleViews.DiffLine("add", b[j++]));
			}
		}
		while (i < a.length) {
			out.add(new RuleViews.DiffLine("del", a[i++]));
		}
		while (j < b.length) {
			out.add(new RuleViews.DiffLine("add", b[j++]));
		}
		return out;
	}

	private static String[] lines(String s) {
		if (s == null || s.isEmpty()) {
			return new String[0];
		}
		return s.replace("\r\n", "\n").split("\n", -1);
	}

}
