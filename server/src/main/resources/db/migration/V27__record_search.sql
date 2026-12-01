-- 기록 검색(search/01, ADR 0017): 부분 일치(ILIKE '%낱말%')를 빠르게 하는 트라이그램 GIN 인덱스.
-- pg_trgm은 PostgreSQL 13부터 '신뢰된 확장'이라 데이터베이스 주인 권한으로 설치된다(슈퍼유저 불필요).
-- 인덱스 식은 search 모듈의 SQL(SearchSql)과 글자 하나까지 같아야 쓰인다. 바꾸면 양쪽을 함께 바꾼다.
create extension if not exists pg_trgm;

-- 세션 요약 칸(한 줄 요약·한 일·결정과 이유·팀원이 알아야 할 것·남은 일·자유 문장, 직접 작업은 커밋 메시지)
create index agent_session_search_trgm on agent_session using gin ((
    coalesce(summary_headline, '') || ' ' || coalesce(summary_done, '') || ' ' || coalesce(summary_decisions, '')
    || ' ' || coalesce(summary_heads_up, '') || ' ' || coalesce(summary_remaining, '') || ' ' || coalesce(summary, '')
) gin_trgm_ops);

-- 세션·직접 작업이 바꾼 파일 경로
create index session_file_path_trgm on session_file using gin (path gin_trgm_ops);

-- 팀에 공유된 원문(원문 공유를 켠 것만 저장된다)
create index agent_event_prompt_trgm on agent_event using gin (prompt gin_trgm_ops) where prompt is not null;
create index agent_event_prompt_team_idx on agent_event (team_id, occurred_at desc) where prompt is not null;

-- 카드 제목·설명·GitHub 이슈 제목
create index work_card_search_trgm on work_card using gin ((
    title || ' ' || coalesce(description, '') || ' ' || coalesce(github_issue_title, '')
) gin_trgm_ops);

-- 카드 대화 댓글
create index card_comment_body_trgm on card_comment using gin (body gin_trgm_ops);
create index card_comment_team_idx on card_comment (team_id, created_at desc);

-- PR 리뷰 본문과 줄 의견(경로 포함)
create index pr_review_body_trgm on pr_review using gin (body gin_trgm_ops) where body is not null;
create index pr_review_comment_search_trgm on pr_review_comment using gin ((
    coalesce(path, '') || ' ' || body
) gin_trgm_ops);

-- 인수인계(담당자 바뀜) 최신순
create index card_activity_assignee_team_idx on card_activity (team_id, occurred_at desc) where kind = 'ASSIGNEE_CHANGED';
