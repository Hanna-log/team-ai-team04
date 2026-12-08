-- 팀원이 웹 내 설정에서 고른 AI별 작업 모델. 비어 있으면(null) 팀원 기본값을 따른다(훅이 아무것도 쓰지 않는다).
-- 본인 기록 키로만 읽고 쓴다(GET·PUT /api/me/models). 다른 팀원·팀 키에는 보이지 않는다.
alter table member
    add column claude_model varchar(100),
    add column codex_model varchar(100),
    add column agy_model varchar(100);
