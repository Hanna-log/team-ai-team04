-- 공용 규칙 버전 저장 때 찾은 보이지 않는 문자·숨은 지시 의심(줄마다 "줄번호\t종류\t발췌")
alter table rule_version add column findings text;
