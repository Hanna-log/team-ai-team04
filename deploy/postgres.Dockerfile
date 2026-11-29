# Postgres 17 + 앱 전용 사용자 초기화 스크립트(데이터 볼륨이 처음 만들어질 때만 돈다)
FROM postgres:17.12@sha256:97fb53376be3e4fb1a8a61421daa69dcc3bf2fa39bda3259f5245f9a455af1a9
COPY --chmod=0755 deploy/postgres-init/01-app-user.sh /docker-entrypoint-initdb.d/01-app-user.sh
