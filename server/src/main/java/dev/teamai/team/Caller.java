package dev.teamai.team;

import java.util.UUID;

import dev.teamai.common.ApiException;

/**
 * 요청을 보낸 주체. 1단계에는 로그인이 없고 키로만 구분한다.
 * <ul>
 * <li>TEAM: 팀 키. 팀원 추가·키 발급과 팀 기록 조회.</li>
 * <li>MEMBER: 팀원 개인 키. 이벤트 전송, 내 원문 조회, 팀 기록(요약) 조회.</li>
 * </ul>
 */
public record Caller(Kind kind, UUID teamId, UUID memberId, String memberName) {

	public enum Kind {

		TEAM, MEMBER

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
			throw ApiException.forbidden("팀원 개인 키가 필요한 작업입니다.");
		}
		return this;
	}

}
