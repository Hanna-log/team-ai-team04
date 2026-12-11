-- 팀원이 고른 활동 시각 공개 단위(웹 내 설정). 다른 팀원과 팀 키에는 내 세션의 시각을 이 단위로 묶어 보여 준다(본인 화면은 항상 분 단위).
-- minute(분 단위, 원래 방식), 30m, 1h, 2h, 3h. 비어 있으면(null) minute로 본다.
alter table member
    add column activity_unit varchar(20);
