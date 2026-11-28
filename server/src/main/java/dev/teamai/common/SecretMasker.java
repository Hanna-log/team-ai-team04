package dev.teamai.common;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 비밀처럼 보이는 문자열을 가린다. 훅 스크립트(.teamai/hooks/send.sh)도 보내기 전에 같은 규칙으로 가리고,
 * 서버는 받을 때 한 번 더 가린다.
 */
public final class SecretMasker {

	public static final String MASK = "[REDACTED]";

	private record Rule(Pattern pattern, String replacement) {
	}

	private static final List<Rule> RULES = List.of(
			// key=value 형태: password=..., POSTGRES_PASSWORD=..., -Dpassword=..., "token": "..."
			new Rule(Pattern.compile(
					"(?i)([\"']?[A-Za-z0-9_.-]*(?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret)[\"']?)(\\s*[=:]\\s*)(\"[^\"]*\"|'[^']*'|[^\\s,;&\"']+)"),
					"$1$2" + MASK),
			// Authorization: Bearer xxx
			new Rule(Pattern.compile("(?i)\\b(bearer)\\s+[A-Za-z0-9._~+/=-]{8,}"), "$1 " + MASK),
			// 알려진 API 키 접두사
			new Rule(Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}"), MASK),
			new Rule(Pattern.compile("\\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}"), MASK),
			new Rule(Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{20,}"), MASK),
			new Rule(Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"), MASK),
			new Rule(Pattern.compile("\\bxox[abprs]-[A-Za-z0-9-]{10,}"), MASK),
			new Rule(Pattern.compile("\\bAIza[0-9A-Za-z_-]{30,}"), MASK),
			new Rule(Pattern.compile("\\btai_[mto]_[A-Za-z0-9]{16,}"), MASK),
			// PEM 개인키 블록
			new Rule(Pattern.compile(
					"-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"), MASK),
			// JWT
			new Rule(Pattern.compile("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"), MASK),
			// 긴 무작위 토큰(영문·숫자가 섞인 32자 이상, 표준 UUID와 순수 영문 식별자는 제외)
			new Rule(Pattern.compile(
					"(?<![A-Za-z0-9_-])(?![0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?![A-Za-z0-9_-]))(?=[A-Za-z0-9_-]*[0-9])(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{32,}(?![A-Za-z0-9_-])"),
					MASK));

	private SecretMasker() {
	}

	public static String mask(String value) {
		if (value == null || value.isEmpty()) {
			return value;
		}
		String result = value;
		for (Rule rule : RULES) {
			result = rule.pattern().matcher(result).replaceAll(rule.replacement());
		}
		return result;
	}

	/** 마스킹 후 최대 길이(maxLength 이하)로 자른다. */
	public static String maskAndTruncate(String value, int maxLength) {
		String masked = mask(value);
		if (masked == null || masked.length() <= maxLength) {
			return masked;
		}
		if (maxLength <= 1) {
			return masked.substring(0, Math.max(0, maxLength));
		}
		return masked.substring(0, maxLength - 1) + "…";
	}

}
