# 01: Java 아키텍처 검사 템플릿

**무엇을 만드나:** 공용 규칙에 적은 아키텍처(계층형, 기능별 모듈)와 기본 패키지로 ArchUnit·Spring Modulith 검사 테스트와 GitHub Actions 설정이 만들어진다. 저장소 안 별도 예제 Spring 프로젝트로 동작을 확인한다(기존 미션 프로젝트는 건드리지 않는다).

**막힘 관계:** 없음 — 바로 시작 가능

**상태:** `done`

## 완료 기준
- [x] 공용 규칙의 아키텍처 유형(계층형, 기능별 모듈)과 기본 패키지를 바탕으로 ArchUnit·Spring Modulith 검사 테스트 템플릿이 생성된다. (`.teamai/hooks/arch_check.py`, 테스트 `.teamai/hooks/tests/test_arch_check.py`)
- [x] 해당 검사를 실행하는 GitHub Actions 워크플로 템플릿이 함께 생성된다. (`.github/workflows/teamai-arch-check.yml`)
- [x] 저장소 내 별도 예제 Spring 프로젝트에서 아키텍처 검사 통과/실패가 확인된다. (`examples/arch-layered`, `examples/arch-modules`, `bash examples/check-arch-examples.sh`)
