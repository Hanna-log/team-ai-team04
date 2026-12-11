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
 * <p>
 * {@code summaryFrequency}는 요약 횟수다. {@code every}(답변이 끝날 때마다·세션 끝, 기본값·원래 방식), {@code reduced}(줄이기:
 * 30분마다·브랜치를 바꿀 때·세션 끝, Antigravity는 10분마다), {@code minimal}(최소: 1시간마다·브랜치를 바꿀 때·세션 끝,
 * Antigravity는 30분마다). 웹 내 설정과 대화 중 명령(키트가 올림) 중 마지막에 바꾼 값을 쓴다. 바꾸기 요청에서 비우면 지금 값을 그대로 둔다(이 칸을 모르는 옛 키트가
 * 요약 모델만 올려도 지워지지 않게).
 * <p>
 * {@code activityUnit}은 활동 시각 공개 단위다. 다른 팀원과 팀 키에는 내 세션의 시작·끝·이벤트 시각을 이 단위로 묶어 보여 준다
 * (본인 화면은 항상 분 단위). {@code minute}(분 단위, 기본값·원래 방식), {@code 30m}, {@code 1h}, {@code 2h}, {@code 3h}.
 * 웹 내 설정에서만 바꾸고, 바꾸기 요청에서 비우면 지금 값을 그대로 둔다.
 * <p>
 * {@code githubLogin}은 내 GitHub 아이디다. 계획판의 "내 담당 이슈 모두 가져오기"가 이 아이디가 담당자인 열린 이슈를 찾는다. 웹 내
 * 설정에서만 바꾸고, 바꾸기 요청에서 비우면 지금 값을 그대로 둔다.
 */
public record AgentModels(String claudeCode, String claudeCodeEffort, String codex, String codexEffort,
		String antigravity, String summaryFrequency, String activityUnit, String githubLogin) {

	public static final AgentModels EMPTY = new AgentModels(null, null, null, null, null, null, null, null);

	private static final java.util.regex.Pattern GITHUB_LOGIN = java.util.regex.Pattern
		.compile("[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?");

	public AgentModels(String claudeCode, String claudeCodeEffort, String codex, String codexEffort,
			String antigravity, String summaryFrequency, String activityUnit) {
		this(claudeCode, claudeCodeEffort, codex, codexEffort, antigravity, summaryFrequency, activityUnit, null);
	}

	/** 활동 시각 공개 단위: 분 단위(기본값). */
	public static final String MINUTE = "minute";

	/** 활동 시각 공개 단위별 묶는 길이(분). 분 단위는 0(묶지 않음). */
	public static final java.util.Map<String, Integer> ACTIVITY_UNIT_MINUTES = java.util.Map.of(MINUTE, 0, "30m", 30,
			"1h", 60, "2h", 120, "3h", 180);

	public AgentModels(String claudeCode, String claudeCodeEffort, String codex, String codexEffort,
			String antigravity, String summaryFrequency) {
		this(claudeCode, claudeCodeEffort, codex, codexEffort, antigravity, summaryFrequency, null);
	}

	/** 공개 단위 값을 묶는 길이(분)로. 모르는 값·{@code null}은 0(분 단위). */
	public static int activityUnitMinutes(String unit) {
		return unit == null ? 0 : ACTIVITY_UNIT_MINUTES.getOrDefault(unit, 0);
	}

	public static final String EVERY = "every";

	public static final String REDUCED = "reduced";

	/** 요약 횟수: 최소(1시간마다·브랜치를 바꿀 때·세션 끝, 세션 끝 신호가 없는 Antigravity는 30분마다). */
	public static final String MINIMAL = "minimal";

	public AgentModels(String claudeCode, String claudeCodeEffort, String codex, String codexEffort,
			String antigravity) {
		this(claudeCode, claudeCodeEffort, codex, codexEffort, antigravity, null);
	}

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
		String sf = pick("요약 횟수", summaryFrequency, Set.of(EVERY, REDUCED, MINIMAL));
		String au = pick("활동 시각 공개 단위", activityUnit, ACTIVITY_UNIT_MINUTES.keySet());
		String gl = githubLogin == null || githubLogin.isBlank() ? null : githubLogin.strip().replaceFirst("^@", "");
		if (gl != null && !GITHUB_LOGIN.matcher(gl).matches()) {
			throw ApiException.badRequest("GitHub 아이디는 영문·숫자·하이픈(-)만 쓸 수 있어요. 예: Hanna-log");
		}
		return new AgentModels(cm, ce, xm, xe, am, sf, au, gl);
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
