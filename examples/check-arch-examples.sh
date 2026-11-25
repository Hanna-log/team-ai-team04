#!/usr/bin/env bash
# 아키텍처 검사 예제 확인: 규칙을 지킨 코드는 통과하고, -Pviolation(일부러 어긴 코드)은 실패해야 해요.
# arch-jpa는 쿼리 수 검사 예제예요: 정상 코드는 통과하고, -Pviolation(N+1 코드)은 "N+1 의심"으로 실패해야 해요.
# 메인 빌드(./gradlew build)에는 들어가지 않아요. 저장소 맨 위에서 실행: bash examples/check-arch-examples.sh
set -u
cd "$(dirname "$0")/.."
status=0
for example in arch-layered arch-modules arch-jpa; do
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
if grep -rqs "N+1 의심: 쿼리 21번(상한 3번)" examples/arch-jpa/build/test-results/test; then
	echo "ok   arch-jpa: N+1 코드가 'N+1 의심: 쿼리 21번(상한 3번)'으로 실패"
else
	echo "FAIL arch-jpa: N+1 실패 메시지를 찾지 못했어요"; status=1
fi
exit $status
