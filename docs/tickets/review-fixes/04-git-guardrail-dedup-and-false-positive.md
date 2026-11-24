# 04: 위험 git 차단 훅 중복 제거 및 셸 오탐 수정

**무엇을 만드나:** 코딩 에이전트가 `Bash` 도구를 실행하기 전에 동작하는 위험 git 차단 훅에서 중복된 패턴 분기와 조건을 걷어내 단일 검사 경로로 통합하고, `git status && echo push`처럼 실제 위험 명령이 아닌 일반 셸 명령이 오탐으로 막히지 않게 한다.

**막힘 관계:** `01: 공용 규칙·용어 및 위험 git 차단 훅 기준 정렬`

**상태:** `done`

## 완료 기준
- [x] 프로젝트 기준의 기본 의존성(`python3`)에 맞춰 전체 JSON 문자열을 정규식으로 훑던 셸 분기와 중복된 경로·패턴 조건을 제거한다.
- [x] 위험 명령 샘플(`git push`, `git reset --hard`, `git clean -fd`, `git branch -D`, `git checkout .`, `git restore .`, 래퍼·셸 체인 포함)은 종료 코드 `2`로 차단된다.
- [x] 안전한 명령 샘플(`git status && echo push`, `git restore --staged .`, `git checkout -b feature/test` 등)은 오탐 없이 종료 코드 `0`으로 허용된다.
