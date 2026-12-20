-- 가져오기를 취소한 GitHub 이슈 카드. 지우면 정기 동기화가 다시 만들므로 카드는 두고 계획판에서만 뺀다.
alter table work_card add column hidden boolean not null default false;
