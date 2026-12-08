package dev.teamai.team;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 웹 내 설정 드롭다운에 보이는 AI별 모델·노력치 허용 목록. 서버가 고정 목록으로 갖고 있다가 {@code GET /api/agent-model-options}로
 * 내려 주고, 저장할 때도 이 목록으로 검사한다. 확인한 값만 넣는다(출처는 각 상수 주석). 새 모델이 나오면 이 파일을 고쳐 배포한다.
 */
public final class AgentModelOptions {

	private AgentModelOptions() {
	}

	/** 드롭다운 한 칸: 저장·설정 파일에 쓰는 값과 화면 이름. */
	public record Option(String value, String label) {
	}

	/** Codex 모델 한 칸: 그 모델이 받는 노력치. */
	public record CodexModel(String value, String label, List<String> efforts) {
	}

	/** 화면에 내려 주는 전체 목록. */
	public record Catalog(List<Option> claudeCodeModels, List<Option> claudeCodeEfforts, List<CodexModel> codexModels,
			List<Option> codexEfforts, List<Option> antigravityModels) {
	}

	/**
	 * Claude Code {@code model}: 공식 문서(code.claude.com/docs/en/model-config) 별칭 표와 본문에 나오는 전체 ID.
	 * {@code default}는 '내 기본값 따름'(비움)과 같아 뺐다. claude-sonnet-5-5·claude-haiku-5-5는 문서 본문에서 확인하지 못해 넣지 않았다.
	 */
	public static final List<Option> CLAUDE_MODELS = List.of(new Option("sonnet", "sonnet (최신 Sonnet)"),
			new Option("opus", "opus (최신 Opus)"), new Option("haiku", "haiku (최신 Haiku)"),
			new Option("fable", "fable (최신 Fable)"), new Option("best", "best (opus와 같음)"),
			new Option("opusplan", "opusplan (계획은 opus, 실행은 sonnet)"),
			new Option("sonnet[1m]", "sonnet[1m] (100만 토큰 문맥)"), new Option("opus[1m]", "opus[1m] (100만 토큰 문맥)"),
			new Option("claude-opus-5-5", "claude-opus-5-5"), new Option("claude-fable-5-2", "claude-fable-5-2"));

	/**
	 * Claude Code {@code effortLevel}(settings 키): low·medium·high·xhigh. {@code max}는 설정 키로는 받지 않는다고 문서에 있어 뺐다
	 * ({@code --effort} 옵션은 max도 받는다).
	 */
	public static final List<Option> CLAUDE_EFFORTS = List.of(new Option("low", "low"), new Option("medium", "medium"),
			new Option("high", "high"), new Option("xhigh", "xhigh"));

	/**
	 * Codex {@code model}과 모델별 {@code model_reasoning_effort}: codex CLI 0.174.0의 {@code codex debug models} 목록 중
	 * 화면에 보이는(visibility=list) 모델과 그 모델이 받는 노력치. 계정·버전마다 다를 수 있다.
	 */
	private static final List<String> SIX = List.of("low", "medium", "high", "xhigh", "max", "ultra");

	private static final List<String> FIVE = List.of("low", "medium", "high", "xhigh", "max");

	public static final List<CodexModel> CODEX_MODELS = List.of(new CodexModel("gpt-6.2-sol", "GPT-6.2-Sol", SIX),
			new CodexModel("gpt-6.2-astra", "GPT-6.2-Astra", SIX), new CodexModel("gpt-6.1-terra", "GPT-6.1 Terra", SIX),
			new CodexModel("gpt-6.1-sol", "GPT-6.1-Sol", SIX), new CodexModel("gpt-6-astra", "GPT-6-Astra", SIX),
			new CodexModel("gpt-6-sol", "GPT-6-Sol", SIX), new CodexModel("gpt-6-luna", "GPT-6-Luna", FIVE),
			new CodexModel("gpt-5.6-luna", "GPT-5.6-Luna", FIVE));

	/** Codex {@code model_reasoning_effort}: 문서(config-reference)에 적힌 값. 모델마다 받는 값이 다르다. */
	public static final List<Option> CODEX_EFFORTS = SIX.stream().map(e -> new Option(e, e)).toList();

	/**
	 * Antigravity {@code agy -p --model}: agy 1.5.25의 {@code agy models} 출력. 이름에 노력치가 붙어 있어(…-high) 노력치를 따로
	 * 고르지 않고 모델 하나로 고른다. 계정마다 다를 수 있다.
	 */
	public static final List<Option> AGY_MODELS = List.of(new Option("gemini-4-neon-low", "Gemini 4 Neon (Low)"),
			new Option("gemini-4-neon-medium", "Gemini 4 Neon (Medium)"),
			new Option("gemini-4-neon-high", "Gemini 4 Neon (High)"),
			new Option("gemini-4-neon-xhigh", "Gemini 4 Neon (XHigh)"),
			new Option("gemini-4-carbon-low", "Gemini 4 Carbon (Low)"),
			new Option("gemini-4-carbon-medium", "Gemini 4 Carbon (Medium)"),
			new Option("gemini-4-carbon-high", "Gemini 4 Carbon (High)"),
			new Option("gemini-4-hydrogen-low", "Gemini 4 Hydrogen (Low)"),
			new Option("gemini-4-hydrogen-medium", "Gemini 4 Hydrogen (Medium)"),
			new Option("gemini-4-hydrogen-high", "Gemini 4 Hydrogen (High)"),
			new Option("gemini-4-hydrogen-xhigh", "Gemini 4 Hydrogen (XHigh)"),
			new Option("gemini-pro-orchestrator-neon", "Orchestrator (Neon)"),
			new Option("gemini-pro-orchestrator", "Orchestrator (Carbon)"),
			new Option("gemini-pro-orchestrator-argon", "Orchestrator (Argon)"),
			new Option("claude-opus-5-5-low", "Claude Opus 5.5 (Low)"),
			new Option("claude-opus-5-5-medium", "Claude Opus 5.5 (Medium)"),
			new Option("claude-opus-5-5-high", "Claude Opus 5.5 (High)"),
			new Option("claude-sonnet-5-5-low", "Claude Sonnet 5.5 (Low)"),
			new Option("claude-sonnet-5-5-medium", "Claude Sonnet 5.5 (Medium)"),
			new Option("claude-sonnet-5-5-high", "Claude Sonnet 5.5 (High)"));

	public static final Catalog CATALOG = new Catalog(CLAUDE_MODELS, CLAUDE_EFFORTS, CODEX_MODELS, CODEX_EFFORTS,
			AGY_MODELS);

	static Set<String> values(List<Option> options) {
		return options.stream().map(Option::value).collect(java.util.stream.Collectors.toUnmodifiableSet());
	}

	static final Map<String, List<String>> CODEX_EFFORTS_BY_MODEL = CODEX_MODELS.stream()
		.collect(java.util.stream.Collectors.toUnmodifiableMap(CodexModel::value, CodexModel::efforts));

}
