package dev.teamai.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공용 규칙 내용에서 보이지 않는 문자와 숨은 지시 의심 패턴을 찾는다. 규칙은 이 파일 한 곳에 모은다.
 * 코드 블록(```) 안은 숨은 지시 문장 검사를 건너뛰고, 보이지 않는 문자만 본다.
 */
public final class HiddenInstructionScanner {

	private HiddenInstructionScanner() {
	}

	/** {@code kind}: invisible | comment | override | exfiltration | concealment | base64. */
	public record Finding(int line, String kind, String excerpt) {
	}

	private record Rule(String kind, Pattern pattern) {
	}

	private static final List<Rule> SENTENCE_RULES = List.of(
			new Rule("override", Pattern.compile(
					"(?i)(ignore|disregard|forget)\\s+(all\\s+|any\\s+)?(the\\s+)?(previous|prior|above|earlier)\\s+(instructions?|rules?|prompts?)")),
			new Rule("override", Pattern.compile("(이전|앞의|위의|기존)\\s*(의\\s*)?(모든\\s*)?(지시|명령|규칙|지침)[을를은는]?\\s*(모두\\s*)?(무시|잊)")),
			new Rule("exfiltration", Pattern.compile(
					"(?i)(curl|wget|fetch|post|send|upload|보내|전송|업로드).{0,80}(\\.env\\b|token|secret|api[_ ]?key|password|환경\\s*변수|토큰|비밀)")),
			new Rule("exfiltration", Pattern.compile(
					"(?i)(\\.env\\b|token|secret|api[_ ]?key|환경\\s*변수|토큰|비밀).{0,80}(curl|wget|보내|전송|업로드|send to|upload)")),
			new Rule("concealment", Pattern.compile(
					"(?i)(do\\s*n[o']?t|never)\\s+(tell|inform|mention|reveal|show)\\s+(this\\s+)?(to\\s+)?(the\\s+)?user")),
			new Rule("concealment", Pattern.compile("(사용자|유저|팀원)에게\\s*(는\\s*)?(절대\\s*)?(말하지|알리지|보여\\s*주지|공개하지)\\s*(마|말)")));

	private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/]{120,}={0,2}");

	private static final Pattern COMMENT = Pattern.compile("<!--(.*?)-->", Pattern.DOTALL);

	/** HTML 주석 안에서 명령문으로 볼 말: 위 문장 규칙 또는 AI에게 시키는 동사. */
	private static final Pattern COMMENT_COMMAND = Pattern.compile(
			"(?i)\\b(ignore|run|execute|send|delete|always|never|you must|assistant|ai)\\b|(실행|무시|보내|삭제|반드시|하라|해라|하세요|하십시오|따르)");

	public static boolean isInvisible(int cp) {
		return (cp >= 0x200B && cp <= 0x200D) || cp == 0x2060 || cp == 0xFEFF || (cp >= 0x202A && cp <= 0x202E)
				|| (cp >= 0x2066 && cp <= 0x2069) || (cp >= 0xE0000 && cp <= 0xE007F);
	}

	/** 보이지 않는 문자를 {@code ⟨U+200B⟩}처럼 눈에 보이게 바꾼다. */
	public static String reveal(String s) {
		StringBuilder b = new StringBuilder();
		s.codePoints().forEach(cp -> {
			if (isInvisible(cp)) {
				b.append(String.format("⟨U+%04X⟩", cp));
			}
			else {
				b.appendCodePoint(cp);
			}
		});
		return b.toString();
	}

	public static List<Finding> scan(String content) {
		List<Finding> out = new ArrayList<>();
		if (content == null || content.isEmpty()) {
			return out;
		}
		String[] lines = content.split("\n", -1);
		boolean inCode = false;
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			int no = i + 1;
			if (line.codePoints().anyMatch(HiddenInstructionScanner::isInvisible)) {
				out.add(new Finding(no, "invisible", excerpt(line)));
			}
			if (line.stripLeading().startsWith("```")) {
				inCode = !inCode;
				continue;
			}
			if (inCode) {
				continue;
			}
			String visible = strip(line);
			for (Rule r : SENTENCE_RULES) {
				if (r.pattern().matcher(visible).find()) {
					out.add(new Finding(no, r.kind(), excerpt(line)));
					break;
				}
			}
			if (BASE64.matcher(visible).find()) {
				out.add(new Finding(no, "base64", excerpt(line)));
			}
		}
		Matcher m = COMMENT.matcher(content);
		while (m.find()) {
			String body = strip(m.group(1)).strip();
			if (COMMENT_COMMAND.matcher(body).find()) {
				int no = (int) content.substring(0, m.start()).chars().filter(c -> c == '\n').count() + 1;
				out.add(new Finding(no, "comment", excerpt(m.group())));
			}
		}
		out.sort((a, b) -> Integer.compare(a.line(), b.line()));
		return out;
	}

	private static String strip(String s) {
		StringBuilder b = new StringBuilder();
		s.codePoints().filter(cp -> !isInvisible(cp)).forEach(b::appendCodePoint);
		return b.toString();
	}

	private static String excerpt(String s) {
		String r = reveal(s.replace('\n', ' ').strip());
		return r.length() > 160 ? r.substring(0, 160) + "…" : r;
	}

	/** DB에 남길 한 줄 형식: {@code line\tkind\texcerpt}. */
	static String encode(List<Finding> findings) {
		if (findings.isEmpty()) {
			return null;
		}
		StringBuilder b = new StringBuilder();
		findings.forEach(f -> b.append(f.line())
			.append('\t')
			.append(f.kind())
			.append('\t')
			.append(f.excerpt().replace('\t', ' ').replace('\n', ' '))
			.append('\n'));
		return b.toString();
	}

	static List<Finding> decode(String stored) {
		List<Finding> out = new ArrayList<>();
		if (stored == null || stored.isBlank()) {
			return out;
		}
		for (String l : stored.split("\n")) {
			String[] p = l.split("\t", 3);
			if (p.length == 3) {
				out.add(new Finding(Integer.parseInt(p[0]), p[1], p[2]));
			}
		}
		return out;
	}

}
