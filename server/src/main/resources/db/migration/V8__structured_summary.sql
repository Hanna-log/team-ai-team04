-- 정해진 칸 세션 요약. 목록 칸은 줄바꿈으로 이어 저장한다(항목 하나는 한 줄). 옛 자유 문장 요약은 summary 칸에 그대로 둔다.
alter table agent_session
    add column summary_headline  varchar(60),
    add column summary_status    varchar(20),
    add column summary_done      text,
    add column summary_decisions text,
    add column summary_heads_up  text,
    add column summary_remaining text;
