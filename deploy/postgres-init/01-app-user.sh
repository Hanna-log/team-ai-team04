#!/usr/bin/env bash
# Postgres 데이터 볼륨이 처음 만들어질 때 한 번만 돈다(deploy/postgres.Dockerfile이 이미지에 넣는다).
# 앱 전용 사용자(teamai, 슈퍼유저 아님)를 만들고 teamai DB의 주인으로 둔다.
if [ -z "${TEAMAI_APP_DB_PASSWORD:-}" ]; then
  echo "TEAMAI_APP_DB_PASSWORD가 필요해요" >&2
  exit 1
fi

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -v app_pw="$TEAMAI_APP_DB_PASSWORD" <<'SQL'
CREATE ROLE teamai LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD :'app_pw';
CREATE DATABASE teamai OWNER teamai;
REVOKE ALL ON DATABASE teamai FROM PUBLIC;
GRANT CONNECT ON DATABASE teamai TO teamai;
SQL
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname teamai <<'SQL'
ALTER SCHEMA public OWNER TO teamai;
SQL
