package dev.teamai.team;

import java.util.UUID;

import dev.teamai.common.ApiException;

/**
 * 요청을 보낸 주체. 1단계에는 로그인이 없고 키로만 구분한다.
 * <ul>
 * <li>TEAM: 팀 키. 팀원 추가·키 발급과 팀 기록 조회.</li>
 * <li>MEMBER: 개인 키. 이벤트 전송, 세션 요약 저장, 팀 기록 조회.</li>
 * </ul>
 */
public record Caller(Kind kind, UUID teamId, UUID memberId, String memberName) {

	public enum Kind {

		TEAM, MEMBER,
		/** 연동 키(GitHub Action용). {@link TeamService#resolveIntegration}으로만 나온다(ADR 0014). */
		INTEGRATION

	}

	public boolean isIntegration() {
		return kind == Kind.INTEGRATION;
	}

	/** 팀 키 또는 연동 키(PR 요약 읽기). */
	public Caller requireTeamOrIntegrationKey(UUID teamId) {
		requireTeam(teamId);
		if (kind == Kind.MEMBER) {
			throw ApiException.forbidden("팀 키나 연동 키가 필요한 작업입니다.");
		}
		return this;
	}

	public Caller requireIntegrationKey() {
		if (!isIntegration()) {
			throw ApiException.forbidden("연동 키가 필요한 작업입니다.");
		}
		return this;
	}

	public boolean isMember() {
		return kind == Kind.MEMBER;
	}

	public boolean isMember(UUID memberId) {
		return isMember() && this.memberId.equals(memberId);
	}

	public Caller requireTeam(UUID teamId) {
		if (!this.teamId.equals(teamId)) {
			throw ApiException.forbidden("이 팀의 키가 아닙니다.");
		}
		return this;
	}

	public Caller requireTeamKey(UUID teamId) {
		requireTeam(teamId);
		if (kind != Kind.TEAM) {
			throw ApiException.forbidden("팀 키가 필요한 작업입니다.");
		}
		return this;
	}

	public Caller requireMemberKey() {
		if (!isMember()) {
			throw ApiException.forbidden("개인 키가 필요한 작업입니다.");
		}
		return this;
	}

}
