/**
 * 팀 데이터 내보내기·실제 삭제·원문 보존 기간 정리(ops/01, ADR 0018). 여러 모듈의 표를 한 번에 읽고 지워야 해서 다른 모듈 Java 코드가
 * 아니라 SQL로 다룬다(읽기는 팀 범위 SELECT, 지우기는 외래 키 순서를 DB 카탈로그에서 읽어 자식부터). 원문 지우기는 원문 주인인 ingest의
 * 공개 메서드를 부른다. 다른 모듈은 이 모듈에 의존하지 않는다.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Team data",
		allowedDependencies = { "common", "team", "ingest" })
package dev.teamai.teamdata;
