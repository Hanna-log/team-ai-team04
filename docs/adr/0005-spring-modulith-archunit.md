# 서버는 Spring Modulith와 ArchUnit으로 모듈 경계를 강제한다

서버는 Java 25 + Spring Boot 4 + Spring Modulith 기반의 단일 배포 애플리케이션(`common`, `team`, `ingest`, `session`)으로 구성하고, `./gradlew build` 시 `ApplicationModules.verify()`와 ArchUnit(`ArchitectureTest`)으로 모듈 의존 방향과 `..internal..`·`..web..` 접근 제한을 자동 검사한다. 여러 코딩 에이전트가 빠르게 코드를 수정하더라도 계층·모듈 경계가 무너지지 않게 컴파일·테스트 단계에서 즉시 잡아내고, 오너의 백엔드 아키텍처 포트폴리오 목적에도 부합하기 때문이다.

## Considered Options

- **TypeScript 단일 스택(Node.js 풀스택)**: 프런트엔드와 언어를 통일할 수 있지만, 컴파일 타임 모듈 캡슐화·아키텍처 검증 도구와 백엔드 포트폴리오 적합성 면에서 Java + Spring Modulith + ArchUnit 조합이 더 유리해 기각했다.
