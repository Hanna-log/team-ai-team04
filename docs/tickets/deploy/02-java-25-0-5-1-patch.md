# 02: 운영 Java 25.0.5.1 패치 업데이트

**무엇을 만드나:** 운영 서버 이미지(`deploy/server.Dockerfile`)의 JDK·JRE 태그를 `25.0.5.1_2`로 올려, 컨테이너 안 Java 25.0.5.1, PostgreSQL 17 기동·Flyway·`/actuator/health`(`observability` 프로파일 포함), 전체 빌드가 통과한다.

**막힘 관계:** 없음 — 바로 시작 가능

**상태:** `done`

## 완료 기준
- [x] `deploy/server.Dockerfile`의 JDK·JRE 태그를 `25.0.5.1_2-jdk-noble`, `25.0.5.1_2-jre-noble`로 변경
- [x] 서버 이미지 빌드 및 컨테이너 안 `java -version` `25.0.5.1` 확인
- [x] 임시 PostgreSQL 17과 함께 메모리 한도 `1536m`으로 기동해 Flyway 전체 적용 및 `/actuator/health` UP 확인 (기본 + `SPRING_PROFILES_ACTIVE=observability`)
- [x] `./gradlew build` 통과
