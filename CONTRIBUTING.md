# 기여 안내

`team-ai` 저장소에 버그 수정이나 기능 개선을 기여할 때 참고하는 안내입니다.

## 1. 기여 흐름

1. 이 저장소를 Fork한 뒤 작업 브랜치를 만듭니다.
2. 변경 사항을 구현하고 아래 로컬 검증을 통과한 뒤 커밋합니다.
3. 원본 저장소의 `main` 브랜치를 대상으로 Pull Request(PR)를 올립니다.

특정 팀 내부 운영에만 필요한 기능은 각 팀의 포크에서 유지하고, 다른 팀도 함께 쓸 수 있는 버그 수정·기능 개선·문서 보완 위주로 PR을 올려 주세요. PR 본문은 [PR 템플릿](.github/pull_request_template.md)의 요약·작동 증거·머지 위험 양식을 따릅니다.

## 2. PR 전 로컬 확인

로컬 실행 방법(PostgreSQL 17 `docker compose up -d`, 서버 `./gradlew :server:bootRun`, 웹 `npm run dev`)은 [README.md](README.md)를 참고하세요. PR을 올리기 전에는 변경한 영역에 맞는 검사를 실행합니다.

```bash
# 서버: 빌드, Spring Modulith 경계 검증, ArchUnit, Testcontainers 통합 테스트 (Docker 필요)
./gradlew build

# 웹: Vitest 단위 테스트 및 TypeScript·Vite 프로덕션 빌드
cd web && npm test && npm run build
```

훅이나 설치 스크립트를 수정한 경우 관련 테스트도 함께 실행합니다.

```bash
# 훅 테스트 (.teamai/hooks/tests/)
bash .teamai/hooks/tests/test_block_dangerous_git.sh
python3 -m unittest discover -s .teamai/hooks/tests -p "test_*.py"

# 설치 스크립트 테스트 (scripts/tests/)
bash scripts/tests/test_install.sh
```

## 3. 설계 원칙

- **기준 및 결정 유지**: [프로젝트 기준](.teamai/standards.md)과 기존 아키텍처 결정([`docs/adr/`](docs/adr/))을 먼저 확인하고, Spring Modulith · ArchUnit 모듈 경계 테스트를 깨지 않는 범위에서 변경합니다.
- **용어 통일**: 코드·문서·PR 설명에서는 [GLOSSARY.md](GLOSSARY.md)에 정해진 용어를 사용합니다.
- **큰 변경·DB 마이그레이션**: 모듈 구조 변경이나 새 Flyway 마이그레이션(`server/src/main/resources/db/migration`)이 포함되면 PR 설명에 변경 이유와 영향 범위를 짧게 남깁니다.

## 4. 보안·개인정보 주의

- 실제 서버 IP, API 키, 기록 키(`tai_m_...`), 팀 키(`tai_t_...`), 개인정보가 포함된 파일이나 문자열을 커밋하지 않습니다.
- 로컬 설정 및 런타임 파일(`.teamai/key`, `.teamai/local.json`, `.teamai/outbox.jsonl`, `.env`, `deploy/.env`)은 [`.gitignore`](.gitignore)에 등록되어 있으므로 강제로 스테이징하지 않도록 주의합니다.
