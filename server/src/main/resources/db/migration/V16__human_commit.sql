-- 직접 작업 커밋: 로컬 git 훅이 보낸 커밋 하나를 닫힌 세션 행(agent = 'human', session_id = 'git-commit-<해시>')으로 남긴다.
-- 팀 기록·카드·매일 요약·인수인계가 AI 세션과 같은 길로 읽는다. 요약 칸에 커밋 메시지 첫 줄(가림)을 둔다.
alter table agent_session
    add column commit_hash varchar(40);
alter table agent_session
    add column commit_branch varchar(255);
