# team-ai 에이전트 길잡이

이 저장소에서 작업하는 모든 코딩 에이전트(Claude Code, Codex, Antigravity 등)는 아래 길잡이를 따라 필요한 문서를 읽고 작업한다.

- **프로젝트 기준**은 [`.teamai/standards.md`](.teamai/standards.md) — 코드·설정·훅을 건드리기 전에 기술 스택 고정 버전, Spring Modulith 모듈 경계, 보안·프라이버시 규칙, 검증 명령을 읽는다.
- **디자인 규칙**은 [`docs/design.md`](docs/design.md) — 화면·부품을 만들 때 정해진 디자인 값, 상태·경고 부품, 글꼴, 접근성 규칙을 따른다.
- **용어**는 [`GLOSSARY.md`](GLOSSARY.md) — 코드·테스트·작업 카드·문서·PR에서 정해진 도메인 용어를 쓰고 `_Avoid_` 표현은 피한다.
- **결정**은 [`docs/adr/`](docs/adr/) — 손대는 영역의 아키텍처 결정을 먼저 읽고, 기존 ADR과 충돌하면 임의로 바꾸지 말고 먼저 알린다.
- **리뷰·테스트·티켓·인수인계·회고 규칙**은 [`docs/agents/`](docs/agents/) — 해당 작업을 수행할 때만 꺼내 읽는다.
  - 작업 카드(티켓) 나누기: [`docs/agents/tickets.md`](docs/agents/tickets.md) (`docs/tickets/<기능>/NN-<slug>.md`)
  - 테스트·구현(TDD): [`docs/agents/testing.md`](docs/agents/testing.md) (합의한 이음새에서 테스트 하나, 구현 하나)
  - 코드 리뷰: [`docs/agents/code-review.md`](docs/agents/code-review.md) (규칙 축·스펙 축 분리 보고)
  - 작업 인수인계: [`docs/agents/handoff.md`](docs/agents/handoff.md)
  - 단계 회고: [`docs/agents/retro.md`](docs/agents/retro.md)
- **PR과 완료 보고**는 [`.github/pull_request_template.md`](.github/pull_request_template.md)의 **3칸 양식**(요약·작동 증거·머지 위험)을 쓴다.
- **구현 전 확인**: 요구사항, 테스트할 이음새, 변경 범위가 애매하면 추측해서 구현하지 말고 먼저 질문한다.
