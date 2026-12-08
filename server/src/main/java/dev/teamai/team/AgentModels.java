package dev.teamai.team;

import java.util.Set;

import dev.teamai.common.ApiException;

/**
 * 팀원이 웹 내 설정에서 고른 AI별 작업 모델과 노력치. {@code null}이면 그 칸은 팀원 기본값을 따른다(훅이 아무것도 쓰지 않고
 * {@code --model}·{@code --effort}도 붙이지 않는다). 훅은 이 값을 team-ai를 쓰는 그 프로젝트 설정에만 넣는다.
 * <ul>
 * <li>{@code claudeCode}·{@code claudeCodeEffort}: {@code .claude/settings.local.json}의 {@code model}·{@code effortLevel}과
 * 요약 {@code claude -p --model --effort}</li>
 * <li>{@code codex}·{@code codexEffort}: {@code .codex/config.toml}의 {@code model}·{@code model_reasoning_effort}와 요약
 * {@code codex exec -m -c model_reasoning_effort=…}</li>
 * <li>{@code antigravity}: 요약 {@code agy -p --model}에만(프로젝트 단위 작업 모델 설정이 없다, 노력치는 모델 이름에 들어 있다)</li>
 * </ul>
 * 값은 {@link AgentModelOptions} 허용 목록에 있어야 한다.
 */
public record AgentModels(String claudeCode, String claudeCodeEffort, String codex, String codexEffort,
		String antigravity) {

	public static final AgentModels EMPTY = new AgentModels(null, null, null, null, null);

	private static final Set<String> CLAUDE_MODELS = AgentModelOptions.values(AgentModelOptions.CLAUDE_MODELS);

	private static final Set<String> CLAUDE_EFFORTS = AgentModelOptions.values(AgentModelOptions.CLAUDE_EFFORTS);

	private static final Set<String> CODEX_EFFORTS = AgentModelOptions.values(AgentModelOptions.CODEX_EFFORTS);

	private static final Set<String> AGY_MODELS = AgentModelOptions.values(AgentModelOptions.AGY_MODELS);

	/** 빈 값은 {@code null}(내 기본값)로 바꾸고, 허용 목록에 없으면 400. Codex는 고른 모델이 받는 노력치만 받는다. */
	public AgentModels normalized() {
		String cm = pick("Claude Code 모델", claudeCode, CLAUDE_MODELS);
		String ce = pick("Claude Code 노력치", claudeCodeEffort, CLAUDE_EFFORTS);
		String xm = pick("Codex 모델", codex, AgentModelOptions.CODEX_EFFORTS_BY_MODEL.keySet());
		String xe = pick("Codex 노력치", codexEffort, CODEX_EFFORTS);
		if (xm != null && xe != null && !AgentModelOptions.CODEX_EFFORTS_BY_MODEL.get(xm).contains(xe)) {
			throw ApiException.badRequest(xm + " 모델은 노력치 " + xe + "를 받지 않아요. 목록에서 다시 골라 주세요.");
		}
		String am = pick("Antigravity 모델", antigravity, AGY_MODELS);
		return new AgentModels(cm, ce, xm, xe, am);
	}

	private static String pick(String label, String value, Set<String> allowed) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String v = value.strip();
		if (!allowed.contains(v)) {
			throw ApiException.badRequest(label + "은(는) 목록에 있는 값만 고를 수 있어요. 비우면 내 기본값을 따라요.");
		}
		return v;
	}

}
