#!/bin/sh
set -eu

run_java() {
  exec java -XX:MaxRAMPercentage=60 -XX:+UseSerialGC "$@"
}

if [ "${1:-}" = --train ]; then
  shift
  run_java -XX:AOTCacheOutput=/tmp/teamai.aot -Dspring.context.exit=onRefresh -jar /app/app.jar "$@"
fi
if [ -f /app/teamai.aot ]; then
  # 기동 진단은 컨테이너 안에 둔다. 매번 JVM이 같은 파일을 덮어쓴다.
  run_java -XX:AOTCache=/app/teamai.aot -Xlog:aot=info:file=/tmp/teamai-aot.log::filecount=0 -jar /app/app.jar "$@"
fi
run_java -jar /app/app.jar "$@"
