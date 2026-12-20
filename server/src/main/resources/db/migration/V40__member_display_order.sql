-- 팀원을 화면에 보여 주는 순서. 비어 있으면 등록한 순서대로 뒤에 온다.
alter table member add column display_order integer;
