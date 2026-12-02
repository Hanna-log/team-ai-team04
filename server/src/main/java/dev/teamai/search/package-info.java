/**
 * 기록 검색(search/01): 세션 요약·바뀐 파일·직접 작업·카드·카드 대화·리뷰·인수인계·공유된 원문을 한 번에 찾는다. 저장하는 것은 없고, 다른
 * 모듈의 표를 읽기 전용 SQL로 훑는다(ADR 0017). Java 코드로는 {@code common}과 {@code team}에만 기대고, 다른 모듈은 {@code search}에
 * 기대지 않는다.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Search", allowedDependencies = { "common", "team" })
package dev.teamai.search;
