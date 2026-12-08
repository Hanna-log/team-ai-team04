package dev.teamai.team;

import java.util.regex.Pattern;

import dev.teamai.common.ApiException;

/**
 * 팀원이 웹 내 설정에서 고른 AI별 작업 모델. {@code null}이면 그 AI는 팀원 기본값을 따른다(훅이 아무것도 쓰지 않고
 * {@code --model}도 붙이지 않는다). 훅은 이 값을 team-ai를 쓰는 그 프로젝트 설정에만 넣는다.
 * <ul>
 * <li>{@code claudeCode}: {@code .claude/settings.local.json}의 {@code model}과 요약 {@code claude -p --model}</li>
 * <li>{@code codex}: {@code .codex/config.toml}의 {@code model}과 요약 {@code codex exec -m}</li>
 * <li>{@code antigravity}: 요약 {@code agy -p --model}에만(프로젝트 단위 작업 모델 설정이 없다)</li>
 * </ul>
 */
public record AgentModels(String claudeCode, String codex, String antigravity) {

	public static final int MAX_LENGTH = 100;

	/**
	 * 별칭({@code sonnet}, {@code sonnet[1m]}), 전체 ID({@code claude-sonnet-5-5}), Antigravity 표시 이름
	 * ({@code Orchestrator (Neon)})까지 받는다. 따옴표·역슬래시·줄바꿈처럼 설정 파일을 깨뜨릴 문자는 받지 않는다.
	 */
	private static final Pattern ALLOWED = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/@()\\[\\] -]*");

	public static final AgentModels EMPTY = new AgentModels(null, null, null);

	/** 앞뒤 빈칸을 지우고 빈 값은 {@code null}(내 기본값)로 바꾼다. 모양이 틀리면 400. */
	public AgentModels normalized() {
		return new AgentModels(clean("Claude Code", claudeCode), clean("Codex", codex), clean("Antigravity", antigravity));
	}

	private static String clean(String label, String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String v = value.strip();
		if (v.length() > MAX_LENGTH || !ALLOWED.matcher(v).matches()) {
			throw ApiException.badRequest(label + " 모델 이름은 " + MAX_LENGTH
					+ "자 이하의 영문·숫자와 . _ - : / @ ( ) [ ] 빈칸만 쓸 수 있어요. 비우면 내 기본값을 따라요.");
		}
		return v;
	}

}
