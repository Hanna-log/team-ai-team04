#!/usr/bin/env bash
# 아키텍처 검사 예제 확인: 규칙을 지킨 코드는 통과하고, -Pviolation(일부러 어긴 코드)은 실패해야 해요.
# 메인 빌드(./gradlew build)에는 들어가지 않아요. 저장소 맨 위에서 실행: bash examples/check-arch-examples.sh
set -u
cd "$(dirname "$0")/.."
status=0
for example in arch-layered arch-modules; do
	if ./gradlew -q -p "examples/$example" test --rerun-tasks >/dev/null 2>&1; then
		echo "ok   $example: 규칙을 지킨 코드 통과"
	else
		echo "FAIL $example: 규칙을 지킨 코드가 실패했어요"; status=1
	fi
	if ./gradlew -q -p "examples/$example" test --rerun-tasks -Pviolation >/dev/null 2>&1; then
		echo "FAIL $example: 어긴 코드가 통과했어요"; status=1
	else
		echo "ok   $example: 어긴 코드 실패"
	fi
done
exit $status
