-- 카드를 만든 팀원(개인 키로 만들었을 때). 카드는 만든 본인(또는 팀 키)만 지울 수 있다.
-- 팀 키·GitHub Action으로 만든 카드와 이 칸이 생기기 전 카드는 비어 있고, 팀 키로만 지운다.
alter table work_card
    add column created_by uuid;
