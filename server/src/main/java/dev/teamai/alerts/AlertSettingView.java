package dev.teamai.alerts;

/** 알림 종류별 켜짐과 웹훅 저장 여부(주소는 매일 요약 설정에서 넣는다). */
public record AlertSettingView(boolean overlap, boolean rules, boolean check, boolean webhookConfigured) {
}
