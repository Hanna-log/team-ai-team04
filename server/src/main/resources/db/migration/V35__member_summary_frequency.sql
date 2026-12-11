-- 팀원이 고른 요약 횟수(웹 내 설정 또는 대화 중 /teamai-summary-frequency). every(답변이 끝날 때마다·세션 끝, 원래 방식),
-- reduced(줄이기: 30분마다·브랜치를 바꿀 때·세션 끝, Antigravity는 10분마다),
-- minimal(최소: 1시간마다·브랜치를 바꿀 때·세션 끝, Antigravity는 30분마다). 비어 있으면(null) every로 본다. 요약은 팀원 본인의 AI로 돌아 사용량도 본인 몫이다.
alter table member
    add column summary_frequency varchar(20);
