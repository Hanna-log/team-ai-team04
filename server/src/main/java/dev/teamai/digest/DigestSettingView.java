package dev.teamai.digest;

/**
 * 매일 진행 요약 설정. 웹훅 주소 원문은 돌려주지 않고 끝 4글자만 {@code webhookHint}로 보인다.
 * @param configured 웹훅 주소가 저장돼 있는지.
 */
public record DigestSettingView(boolean configured, String webhookHint, int sendHour, boolean enabled,
		String timeZone) {
}
