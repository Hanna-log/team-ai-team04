package dev.teamai.board;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 작업 카드의 건드릴 파일 범위(경로 패턴)와 저장소 상대 경로를 맞춘다. 겹침 계산과 작업 전 경고가 같은 규칙을 쓴다.
 * <ul>
 * <li>{@code **}: 여러 폴더(없어도 됨), {@code *}: 폴더 구분자({@code /})를 넘지 않는 글자들, {@code ?}: 글자 하나</li>
 * <li>와일드카드 없는 패턴은 같은 파일이거나 그 폴더 아래 파일이면 맞는다({@code auth} → {@code auth/a.java}).</li>
 * <li>{@code /}로 끝나는 패턴은 그 폴더 아래 전부다. 앞의 {@code ./}·{@code /}와 역슬래시는 정리한다.</li>
 * </ul>
 */
public final class PathPatterns {

	private static final List<String> OVERLAP_IGNORED_PREFIXES = List.of(".teamai/", ".github/");

	private PathPatterns() {
	}

	/**
	 * 팀 공용 설정·자동화 경로({@code .teamai/}, {@code .github/})는 pull·merge 때 여러 팀원에게 동시에
	 * 잡히기 쉬워 겹침 감지·알림 대상에서 제외한다.
	 */
	public static boolean isIgnoredForOverlap(String raw) {
		String path = normalize(raw);
		return path.equals(".teamai") || path.equals(".github")
				|| OVERLAP_IGNORED_PREFIXES.stream().anyMatch(path::startsWith);
	}

	public static boolean matches(String pattern, String path) {
		String p = normalize(pattern);
		String f = normalize(path);
		if (p.isEmpty() || f.isEmpty()) {
			return false;
		}
		if (p.endsWith("/")) {
			p = p + "**";
		}
		if (p.indexOf('*') < 0 && p.indexOf('?') < 0) {
			return f.equals(p) || f.startsWith(p + "/");
		}
		return toRegex(p).matcher(f).matches();
	}

	public static boolean matchesAny(Collection<String> patterns, String path) {
		return patterns.stream().anyMatch(p -> matches(p, path));
	}

	public static String normalize(String raw) {
		if (raw == null) {
			return "";
		}
		String s = raw.strip().replace('\\', '/');
		while (s.startsWith("./")) {
			s = s.substring(2);
		}
		while (s.startsWith("/")) {
			s = s.substring(1);
		}
		return s;
	}

	private static Pattern toRegex(String glob) {
		StringBuilder re = new StringBuilder();
		int i = 0;
		while (i < glob.length()) {
			char c = glob.charAt(i);
			if (c == '*') {
				boolean dbl = i + 1 < glob.length() && glob.charAt(i + 1) == '*';
				if (dbl) {
					boolean slash = i + 2 < glob.length() && glob.charAt(i + 2) == '/';
					re.append(slash ? "(?:.*/)?" : ".*");
					i += slash ? 3 : 2;
					continue;
				}
				re.append("[^/]*");
			}
			else if (c == '?') {
				re.append("[^/]");
			}
			else {
				re.append(Pattern.quote(String.valueOf(c)));
			}
			i++;
		}
		return Pattern.compile(re.toString());
	}

}
