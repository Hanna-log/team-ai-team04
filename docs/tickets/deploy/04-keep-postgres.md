# 04. 바뀌지 않은 PostgreSQL은 배포 때 유지

**무엇을 만드나** 운영자가 배포할 때 PostgreSQL 이미지와 실행 설정이 같으면 실행 중인 컨테이너를 유지한다. 이미지 또는 실행 설정이 바뀌면 기존 데이터 볼륨을 이어서 쓴다.

**막힘 관계** 03 배포할 때 JDK 25 AOT 캐시를 만들어 서버 기동 줄이기

**상태** `done`

## 확인할 이음새

- Kiri의 `build → up`에서 입력에 따라 PostgreSQL 컨테이너가 유지되거나 교체되는지 확인한다. 운영 containerd 이미지 저장소의 attestation 동작은 운영에서 별도 이미지로 확인했다.
- 배포 스크립트의 Docker·SSH 경계에서 원격 빌드에 전달하는 환경 변수, AOT 훈련, `TEAMAI_AOT=off`를 검증한다.

## 완료 기준

- [x] Kiri에서 같은 입력으로 두 번 빌드하고 올리면 PostgreSQL 컨테이너가 유지된다.
- [x] Dockerfile, 초기화 스크립트, Compose 실행 설정을 각각 바꾸면 재생성된다. 고정된 기반 이미지 digest 갱신도 일반 빌드 경로를 따른다.
- [x] 운영의 별도 이미지 시험에서 같은 입력의 이미지 ID를 유지한 환경 변수를 배포 스크립트의 원격 빌드에 전달한다.
- [x] AOT 훈련과 `TEAMAI_AOT=off` 배포 시험이 통과한다.
- [x] PostgreSQL 유지 후 남는 health 대기와 Caddy 교체 순서를 확인한다.

## 확인 결과

- 운영(Docker 29.1.3, Compose 2.40.3, containerd 이미지 저장소, Buildx 플러그인 없음)에서 `545d555`를 두 번 배포하니 PostgreSQL이 두 번 모두 교체됐다. 실행 매니페스트와 config digest는 같았고, attestation 매니페스트가 달라 이미지 인덱스 ID가 바뀌었다. [Compose의 이미지 ID 기록](https://github.com/docker/compose/blob/v2.40.3/pkg/compose/build.go#L292-L300), [교체 판정](https://github.com/docker/compose/blob/v2.40.3/pkg/compose/convergence.go#L331-L345)
- 운영에서 별도 이미지로 조건마다 같은 입력을 두 번 빌드했다. 기본값, `provenance: false` 단독, `provenance: false`와 `sbom: false` 조합에서는 모두 두 이미지 ID가 달랐다. `BUILDX_NO_DEFAULT_ATTESTATIONS=1`에서는 두 이미지 ID가 같았고 attestation은 없었다.
- Kiri의 `bash deploy/tests/test_postgres_recreate.sh kiri`는 컨테이너 유지·교체 네 시나리오를 확인한다. `test_deploy.sh`는 모의 SSH와 Docker 경계에서 원격 빌드에 환경 변수 값 `1`이 전달되는지 확인한다. 수정된 배포 스크립트의 운영 배포 결과와 끊김 시간은 다음 운영 배포에서 확인한다. 기존 컨테이너가 attestation을 포함한 인덱스 ID로 만들어졌다면 첫 배포에서 PostgreSQL이 한 번 교체된다.
- Kiri의 같은 의존 관계를 가진 시험에서 건강한 PostgreSQL은 즉시 통과했고, 서버 정지 → Caddy 정지 → 서버 시작 → Caddy 시작 순서였다. Compose 2.40.3은 이미 건강한 PostgreSQL도 500ms 뒤 처음 확인한다. 다음 운영 배포에서 컨테이너 이벤트와 외부 HTTP 응답을 함께 기록해 이 대기와 Caddy 교체 구간을 측정하고, Caddy 입력이 같을 때 프록시를 유지할지 판단한다. [Compose 2.40.3 health 확인](https://github.com/docker/compose/blob/v2.40.3/pkg/compose/convergence.go#L475-L505)
