# 공용 합성 테스트 데이터

PostgreSQL을 사용하는 Spring Boot 팀 저장소에서 같은 테스트 초기 상태를 재현할 때
이 디렉터리를 선택해 복사합니다. 두 테이블로 구성된 참조 스키마에서 데이터와 관계를
먼저 검증하고, 적용할 프로젝트의 기존 스키마에 맞춰 INSERT를 옮길 수 있습니다.

## 시나리오 선택

| 선택 값 | 팀원 | 활동 |
| --- | --- | --- |
| `baseline@v1` | 101 | 201 한 건 |
| `empty-activity@v1` | 101 | 0건 |
| `busy-activity@v1` | 101 | 201–204 네 건 |

각 데이터 SQL 파일은 `v1/schema.sql`을 적용한 빈 DB에서 독립적으로 실행할 수 있습니다. 팀원 이름은
`Fixture Member`로 고정합니다. 활동 201의 시각은 2025-01-01 09:00:00 UTC이고,
활동 202–204는 같은 날 09:05, 09:10, 09:15 UTC입니다. 모든 활동은 팀원 101을
참조합니다. 실행 환경은 PostgreSQL 17.6과 UTC를 사용하며 결과는 각 테이블의
ID 오름차순으로 출력합니다. 스키마, ID, 시각, 행 구성이 바뀌면 새 버전으로 보관하고
기존 시나리오 이름·버전의 초기 상태는 유지합니다.

## 격리 실행

macOS 또는 Linux의 Bash와 로컬 Docker가 필요합니다. 선택된 Docker 컨텍스트는
Unix 소켓을 사용해야 합니다. 참조 실행 전에 로컬에 이미지를 준비합니다.

```bash
docker pull postgres:17.6
bash templates/test-fixtures/run.sh baseline@v1
bash templates/test-fixtures/tests/reproducibility.sh
```

실행기는 시나리오 이름·버전을 받아 매번 새 컨테이너에서 참조 스키마와 해당 데이터
하나를 한 트랜잭션으로 적용합니다. 컨테이너는 네트워크 없이 시작하며 호스트 포트를
열지 않습니다. SQL은 컨테이너 내부 Unix 소켓을 사용하고, 성공 시 표준 출력에
한 줄짜리 JSON을 남깁니다. 종료 시 이번 실행의 컨테이너와 익명 볼륨을 제거합니다.
SQL 오류나 정리 오류는 종료 코드로 확인합니다. Docker가 정리를 거부하면 오류에
해당 컨텍스트와 컨테이너 ID가 표시됩니다.

## 기존 Spring Boot 프로젝트에 적용

예를 들어 테스트 대상 프로젝트에 팀원과 활동 테이블이 이미 있다면, 선택한
`v1/baseline.sql`의 INSERT를 실제 테이블명과 필수 열에 맞춰 옮깁니다. 팀원 101을
먼저 넣고 그 팀원을 참조하는 활동 201을 2025-01-01 09:00:00 UTC로 넣는 순서를
유지합니다. 프로젝트가 UUID를 쓰면 같은 역할에 고정 UUID를 배정합니다.
시퀀스 키를 쓰고 테스트가 신규 행을 추가한다면 프로젝트의 ID 발급 규칙에 맞춰
충돌을 피합니다.

옮긴 INSERT는 테스트 리소스(`src/test/resources/fixtures/v1/baseline.sql`)에
저장합니다. 기존 PostgreSQL 통합 테스트에서 Spring Boot 컨텍스트가 프로젝트의
Flyway 마이그레이션을 마친 뒤 아래처럼 로드합니다. 각 시나리오는 새 테스트 DB에서 실행합니다.

```java
@Test
@Sql("/fixtures/v1/baseline.sql")
void showsOneActivityForTheMember() {
    // 프로젝트의 조회 경계에서 팀원과 활동 한 건을 확인한다.
}
```

로컬과 CI 모두 팀에서 쓰던 명령을 유지합니다. team-ai의 로컬 개발 환경은
`docker compose up -d` 후 `./gradlew :server:bootRun`으로 기존 Flyway 마이그레이션을
실행합니다. 서버 검증 명령인 `./gradlew build`를 로컬·CI에서 실행하면
`TestcontainersConfiguration`이 제공하는 격리 PostgreSQL에 같은 마이그레이션이
적용되며, 위 방식으로 연결한 테스트만 시나리오를 로드합니다. 개발용 DB에는
프로젝트의 기존 마이그레이션만 적용합니다.
