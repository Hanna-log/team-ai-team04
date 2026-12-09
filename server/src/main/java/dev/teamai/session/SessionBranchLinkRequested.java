package dev.teamai.session;

import java.util.UUID;

/**
 * 카드에 아직 연결되지 않은 AI 세션이 SessionStart·Stop에 브랜치를 실어 왔을 때 발행된다. board 모듈이 브랜치로 같은 팀 카드를 찾아
 * 연결한다.
 */
public record SessionBranchLinkRequested(UUID sessionPk, UUID teamId, String branch) {
}
