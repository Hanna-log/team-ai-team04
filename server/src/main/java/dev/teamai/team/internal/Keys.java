package dev.teamai.team.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * 키 생성과 해시. 키는 32자 무작위(약 190비트)라서 느린 해시 대신 SHA-256으로 충분하다.
 */
public final class Keys {

	public static final String MEMBER_PREFIX = "tai_m_";

	public static final String TEAM_PREFIX = "tai_t_";

	private static final char[] ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

	private static final SecureRandom RANDOM = new SecureRandom();

	private Keys() {
	}

	public static String newMemberKey() {
		return MEMBER_PREFIX + random(32);
	}

	/** 웹 세션 토큰. 키가 아니라 쿠키에만 실린다(ADR 0013). */
	public static final String SESSION_PREFIX = "tai_s_";

	public static String newSessionToken() {
		return SESSION_PREFIX + random(43);
	}

	/** 연동 키(GitHub Action용, ADR 0014). PR 요약 읽기와 리뷰 보내기만 된다. */
	public static final String INTEGRATION_PREFIX = "tai_i_";

	public static String newIntegrationKey() {
		return INTEGRATION_PREFIX + random(32);
	}

	public static String newTeamKey() {
		return TEAM_PREFIX + random(32);
	}

	public static String hash(String rawKey) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(rawKey.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public static String prefix(String rawKey) {
		return rawKey.substring(0, Math.min(rawKey.length(), 10));
	}

	private static String random(int length) {
		StringBuilder sb = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
		}
		return sb.toString();
	}

}
