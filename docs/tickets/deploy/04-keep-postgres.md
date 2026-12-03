# 04. 바뀌지 않은 PostgreSQL은 배포 때 유지

**무엇을 만드나** 운영자가 배포할 때 PostgreSQL 이미지와 실행 설정이 같으면 실행 중인 컨테이너를 유지한다. 이미지 또는 실행 설정이 바뀌면 기존 데이터 볼륨을 이어서 쓴다.

**막힘 관계** 03 배포할 때 JDK 25 AOT 캐시를 만들어 서버 기동 줄이기

**상태** `done`

## 확인할 이음새

- Compose의 `build → up`에서 이미지 ID, 설정 해시, 컨테이너 ID를 비교한다. Kiri의 로컬 이미지 저장소와 OCI 내보내기로 각각 컨테이너 교체와 attestation에 따른 digest 차이를 확인한다.
- 배포 스크립트의 Docker·SSH 경계에서 AOT 훈련과 `TEAMAI_AOT=off`를 검증한다. 운영 끊김 시간은 다음 배포에서 따로 측정한다.

## 완료 기준

- [x] 같은 입력으로 계속 배포하면 PostgreSQL 컨테이너가 유지된다.
- [x] Dockerfile, 초기화 스크립트, Compose 실행 설정을 각각 바꾸면 재생성된다. 고정된 기반 이미지 digest 갱신도 일반 빌드 경로를 따른다.
- [x] AOT 훈련과 `TEAMAI_AOT=off` 배포 시험이 통과한다.
- [x] PostgreSQL 유지 후 남는 health 대기와 Caddy 교체 순서를 확인한다.

## 확인 결과

- `bash deploy/tests/test_postgres_recreate.sh kiri`의 네 시나리오와 기존 배포·백업·healthcheck 시험 94개를 통과했다.
- Kiri(Docker 27.5.1, Compose 5.8.0)에서 수정 전 두 배포의 이미지 ID `fdff55a9bd54`, 설정 해시 `6afbc6861c92`, 컨테이너 ID `54ec3d450df4`가 같았다. 수정 후 두 배포에서도 세 값이 같았다.
- 같은 PostgreSQL 입력을 OCI로 내보내면 provenance를 켰을 때 ARM64 실행 매니페스트 `ef8e0471f4a1`은 같고 인덱스 digest는 `afe31d3a4981`에서 `adfdf96cf768`로 바뀌었다. provenance를 끈 두 빌드는 모두 `ef8e0471f4a1`을 내보냈다. 운영의 containerd 이미지 저장소에서 Compose 2.40.3이 인덱스 ID를 비교하는 동작과 일치한다. 기존 컨테이너가 attestation을 포함한 인덱스 ID로 만들어졌다면 첫 수정 배포에서 PostgreSQL이 한 번 재생성된다. [Compose의 이미지 ID 기록](https://github.com/docker/compose/blob/v2.40.3/pkg/compose/build.go#L292-L300), [교체 판정](https://github.com/docker/compose/blob/v2.40.3/pkg/compose/convergence.go#L331-L345), [재현 보고](https://github.com/docker/compose/issues/13636)
- Kiri의 같은 의존 관계를 가진 시험에서 건강한 PostgreSQL은 즉시 통과했고, 서버 정지 → Caddy 정지 → 서버 시작 → Caddy 시작 순서였다. Compose 2.40.3은 이미 건강한 PostgreSQL도 500ms 뒤 처음 확인한다. 다음 운영 배포에서 컨테이너 이벤트와 외부 HTTP 응답을 함께 기록해 이 대기와 Caddy 교체 구간을 측정하고, Caddy 입력이 같을 때 프록시를 유지할지 판단한다. [Compose 2.40.3 health 확인](https://github.com/docker/compose/blob/v2.40.3/pkg/compose/convergence.go#L475-L505)
