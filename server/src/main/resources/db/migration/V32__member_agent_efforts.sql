-- 웹 내 설정의 AI별 노력치(Claude Code effortLevel, Codex model_reasoning_effort). 비어 있으면(null) 팀원 기본값을 따른다.
-- 모델 칸은 이제 서버 허용 목록(AgentModelOptions)에서만 고른다. V31 때 글자로 넣은 값 중 목록에 없는 것은 비운다(내 기본값으로).
alter table member
    add column claude_effort varchar(20),
    add column codex_effort varchar(20);

update member set claude_model = null
where claude_model is not null and claude_model not in
    ('sonnet', 'opus', 'haiku', 'fable', 'best', 'opusplan', 'sonnet[1m]', 'opus[1m]', 'claude-opus-5-5', 'claude-fable-5-2');

update member set codex_model = null
where codex_model is not null and codex_model not in
    ('gpt-6.2-sol', 'gpt-6.2-astra', 'gpt-6.1-terra', 'gpt-6.1-sol', 'gpt-6-astra', 'gpt-6-sol', 'gpt-6-luna', 'gpt-5.6-luna');

update member set agy_model = null
where agy_model is not null and agy_model not in
    ('gemini-4-neon-low', 'gemini-4-neon-medium', 'gemini-4-neon-high', 'gemini-4-neon-xhigh',
     'gemini-4-carbon-low', 'gemini-4-carbon-medium', 'gemini-4-carbon-high',
     'gemini-4-hydrogen-low', 'gemini-4-hydrogen-medium', 'gemini-4-hydrogen-high', 'gemini-4-hydrogen-xhigh',
     'gemini-pro-orchestrator-neon', 'gemini-pro-orchestrator', 'gemini-pro-orchestrator-argon',
     'claude-opus-5-5-low', 'claude-opus-5-5-medium', 'claude-opus-5-5-high',
     'claude-sonnet-5-5-low', 'claude-sonnet-5-5-medium', 'claude-sonnet-5-5-high');
