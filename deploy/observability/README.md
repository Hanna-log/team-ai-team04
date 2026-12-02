# team-ai 운영 관측

기본 배포의 Caddy는 API와 웹을 그대로 제공하고 Actuator에서는 `/actuator/health`만 프록시한다. 관측이 필요할 때 운영자가 아래 Compose 구성을 추가한다.

```text
브라우저 ── Caddy HTTPS 또는 SSH 포워딩 ── Grafana
                            ├─ Prometheus:9090 ── server:8080/actuator/prometheus
                            └─ Loki:3100 ← Alloy ← 서버 상태 로그 볼륨 (읽기 전용)
```

## 격리 환경에서 시작

저장소 루트에서 전용 로컬 Docker 엔진을 선택한 뒤 실행한다. 프로젝트와 이미지를 공유하는 배포 엔진에는 이 검증을 실행하지 않는다. 임시 파일의 DB·Grafana 비밀번호는 매 실행 새로 생성하며 Grafana 비밀번호는 다른 운영 비밀번호와 구분한다.

```bash
umask 077
local_env="$(mktemp)"
{
  printf 'POSTGRES_PASSWORD=%s\n' "$(openssl rand -hex 24)"
  printf 'TEAMAI_APP_DB_PASSWORD=%s\n' "$(openssl rand -hex 24)"
  printf 'TEAMAI_GRAFANA_ADMIN_PASSWORD=%s\n' "$(openssl rand -hex 24)"
  printf '%s\n' TEAMAI_HOST=localhost TEAMAI_TLS=internal \
    TEAMAI_HTTP_PORT=127.0.0.1:18080 TEAMAI_HTTPS_PORT=127.0.0.1:18443 \
    TEAMAI_PUBLIC_PORT_SUFFIX=:18443 TEAMAI_GRAFANA_PORT=13000
} >"$local_env"

observe() {
  docker compose --env-file "$local_env" -p teamai-observe-local \
    -f deploy/compose.prod.yaml -f deploy/observability/compose.yaml "$@"
}
observe config --quiet
observe up -d --build
```

Grafana는 `http://127.0.0.1:13000`에서 열린다. `admin`으로 로그인할 때 임시 파일의 `TEAMAI_GRAFANA_ADMIN_PASSWORD` 값을 사용한다. 등록과 익명 접속은 꺼져 있다. 환경 변수는 데이터 볼륨 최초 생성 때 초기 암호를 설정한다. 기존 볼륨의 비밀번호 변경은 Grafana에서 한다.

## 운영 배포에서 활성화

운영 전에 위 격리 검증을 마친다. 운영 서버의 `deploy/.env`에 별도로 생성한 `TEAMAI_GRAFANA_ADMIN_PASSWORD`를 추가한 뒤 관리 PC에서 다음 명령을 실행한다.

```bash
bash deploy/deploy.sh <ssh-별칭> --with-observability
```

이후 일반 배포도 같은 Compose 프로젝트에 있는 관측 컨테이너를 발견하면 정지 상태까지 확인해 관측 구성을 유지한다. 서비스 변경 전에 두 Compose 파일과 Grafana 비밀번호 설정을 검사한다. 이전 서비스를 정리할 때는 대상을 확인하고 별도로 진행한다.

## 운영자 접속과 보존

- `TEAMAI_GRAFANA_HOST`를 비우면 호스트 루프백 TCP 3000으로 관리한다. 관리 PC에서 `ssh -N -o ExitOnForwardFailure=yes -L 127.0.0.1:13000:127.0.0.1:3000 <운영자>@<호스트>`를 실행하고 `http://127.0.0.1:13000`에서 Grafana에 로그인한다.
- 항상 같은 HTTPS 주소에서 접속하려면 DNS가 서버를 가리키게 하고 `deploy/.env`에 별도 관측 호스트를 `TEAMAI_GRAFANA_HOST`에 따옴표 없이 넣는다. 별도의 게이트 비밀번호를 만들고 `caddy hash-password --algorithm bcrypt`에 표준 입력으로 넣어 생성한 해시를 `TEAMAI_GRAFANA_GATE_PASSWORD_HASH`에 작은따옴표로 감싸 저장한다. 일반 배포에서 이 설정을 읽고 Caddy가 HTTPS 인증서를 발급하고 갱신한다. 브라우저는 게이트 사용자 `operator` 인증과 Grafana 계정 로그인을 거친다. Grafana는 HTTPS 전용 세션 쿠키를 사용한다.
- HTTPS 연결은 기존 Caddy의 80·443과 Grafana 전용 Docker 네트워크를 사용한다. 배포 후 메인 앱 health가 200, 공개 `/actuator/prometheus`가 404, 관측 호스트의 인증 전 응답이 401인지 확인한다.
- Prometheus TCP 9090과 Loki TCP 3100은 별도 Compose 내부망에서 사용한다. Prometheus는 15초마다 수집하며 7일 또는 512MB 한도에 따라 오래된 블록을 제거한다. WAL과 압축 중인 블록은 이 한도를 추가로 사용한다. Grafana는 로그인한 운영자에게 두 저장소에 대한 조회를 제공한다.
- Tomcat은 날짜별 HTTP 상태 로그에 시각, 상태 코드, 처리 시간만 기록하고 3일이 지난 파일을 정리한다. Alloy는 그 볼륨을 읽기 전용으로 마운트하고 이 형식과 일치하는 4xx·5xx 행만 Loki로 전달한다. Loki 보관 기간은 72시간이며 파일 정리와 압축 시간은 별도다. 로그 보관처는 컨테이너의 저장 상태를 유지하므로 호스트 여유 디스크를 확인한다.
- 위치 관리용 Alloy 임시 저장소는 재시작 때 비워진다. 재시작 후에는 새 로그부터 전달하고, Loki에 들어간 로그는 보관 기간 동안 조회할 수 있다. 요청 ID, URL·쿼리, IP, 헤더·쿠키·키, 요청 본문, 예외 메시지·스택 트레이스는 상태 로그의 필드에 포함되지 않는다. 수집기는 Docker 소켓이나 앱 환경에 접근하지 않는다.

## 같은 Caddy에 사이트 추가

- 추가 사이트를 운영하려면 DNS가 서버를 가리키는지 확인하고(예: `extra.example.com`), 서버의 `deploy/sites/local/<site-name>/` 아래에 사이트 전용 Caddyfile과 `compose.yaml` 오버레이를 둔다.
- 오버레이에서 `caddy` 서비스에 사이트 블록을 `/etc/caddy/sites/<site-name>.Caddyfile`로 읽기 전용 마운트하고, 정적 파일이나 추가 볼륨도 읽기 전용으로 마운트한다. 메인 Caddyfile이 `/etc/caddy/sites/*.Caddyfile`을 불러오므로 Grafana HTTPS와 동시에 켤 수 있다.
- `deploy/sites/local/`은 Git에서 무시되며 `deploy.sh`의 `rsync --delete`에서도 보존된다. 배포 시 `deploy/sites/local/*/compose.yaml`이 있으면 정렬된 순서로 자동 포함된다. 사이트를 끄려면 서버에서 해당 `compose.yaml`을 제거하거나 옮긴 뒤 다시 배포한다.
- 추가 사이트 구성이 바뀌면 Compose 설정 변경으로 Caddy가 재생성된다. 일반 배포는 모든 서비스의 이미지도 빌드하므로 다른 서비스의 이미지나 설정이 바뀌면 해당 컨테이너도 재생성될 수 있다. Caddy 재생성 중 공개 HTTPS 연결이 잠시 끊길 수 있다.

## 검증

격리 시스템이 뜬 뒤 기본 API 인증 응답과 health, 공개 Actuator 차단을 확인한다. 아래 `-k`는 임시 Caddy 내부 인증서 검증에만 사용한다.

```bash
base=https://localhost:18443
curl -kfsS "$base/actuator/health"                    # 200, {"status":"UP"}
curl -ksS -o /dev/null -w '%{http_code}\n' "$base/api/me"  # 401
curl -ksS -o /dev/null -w '%{http_code}\n' "$base/actuator/prometheus"  # 404
curl -fsS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:13000/api/user  # 인증 전 401
```

Grafana 로그인 후 **team-ai 운영** 대시보드에서 메트릭 수집 상태, 5분 요청·오류 수, 응답 지연, 오류율, DB 연결 풀, JVM 힙·CPU를 본다. 메트릭 수집 상태는 Prometheus가 서버를 스크레이프할 수 있는지 보여 준다. 외부 서비스 접속은 위의 health 요청으로 확인한다. 기록 수집 API 패널은 단건과 배치를 나눠 서버 응답 지연을 보여 준다. p95·p99는 5분 히스토그램의 추정치이며, 각각 요청 20건·100건 미만인 구간은 비워 둔다. k6 클라이언트 측 결과는 실행 산출물에서 확인한다. [Google SRE 핵심 지표](https://sre.google/sre-book/monitoring-distributed-systems/#the-four-golden-signals) · [Prometheus 히스토그램](https://prometheus.io/docs/practices/histograms/)

`/api/me` 같은 무해한 요청을 보내고 두 번 이상 수집될 때까지 기다린다. **HTTP 오류 상태 로그**에서 **로그 상태**를 `401`로 선택하면 해당 상태 로그를 찾을 수 있다. 세부 조회가 필요하면 Explore에서 Loki를 열고 아래 쿼리를 실행한다.

```logql
{app="teamai", status="401"}
```

GitHub Actions의 **Ingest k6 smoke**는 수동 실행이다. 매 실행 로컬 루프백 API와 폐기 PostgreSQL을 만들고 기존 30초 수집 스모크를 실행한다. **ingest-k6-smoke** 결과물에 `k6.txt`, `summary.json`, `health.json`을 생성된 범위에서 보존한다. k6 실패도 작업 실패로 남으며 업로드는 시도한다.

격리 환경에서 로컬 k6를 실행할 때만 아래와 같이 임시 Caddy 주소를 지정한다. 로컬 자체 서명 인증서를 위해 이 명령에서만 TLS 인증서 확인을 건너뛴다.

```bash
results="$(mktemp -d)"
BASE_URL="$base" k6 run --insecure-skip-tls-verify \
  --summary-export="$results/summary.json" perf/k6/ingest-smoke.js
```

검증을 마친 뒤 위에서 만든 **격리 프로젝트**만 제거한다.

```bash
observe down --volumes
rm -f "$local_env"
```
