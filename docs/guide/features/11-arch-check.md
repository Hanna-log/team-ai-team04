# 아키텍처·N+1 검사

> 누구의 AI가 코드를 쓰든 팀이 고른 구조를 지키게 해요.

## 무엇을 하나

Java·Gradle 저장소에서 팀이 고른 구조(계층형 또는 기능별 모듈)를 어기면 검사 테스트가 잡아요.

- **검사 만들기:** `.teamai/standards.md`의 아키텍처 칸을 읽어 검사 테스트와 GitHub 워크플로(`teamai-arch-check.yml`)를 만들어요.
- **세션 끝 검사:** AI가 멈출 때 이 세션에서 `.java` 파일이 바뀌었으면 검사만 돌려요. 실패하면 어긴 규칙과 파일을 AI에게 돌려줘서 그 자리에서 고치게 해요(한 세션에 2번까지).
- **N+1 검사:** 아키텍처 칸에 `jpa: true`를 적으면 요청 한 번의 쿼리 수를 세서, 상한을 넘으면 **N+1 의심**을 알려요.
- 결과(통과·실패·시간 초과)는 연결된 계획판 카드에 배지로 보여요.

## 누구에게 좋은가

- **AI를 쓰는 팀원:** AI가 구조를 어기면 세션이 끝나기 전에 스스로 고쳐요.
- **AI를 안 쓰는 팀원:** 내가 직접 짠 코드도 PR·push 때 같은 검사를 받아요. 카드 배지로 결과를 봐요.

## 어떻게 쓰나

1. `.teamai/standards.md`에 아키텍처 칸을 적어요.

   ```teamai-architecture
   type: layered
   basePackage: com.example.app
   ```

2. 저장소 맨 위에서 `python3 .teamai/hooks/arch_check.py`를 한 번 실행해요. 이미 있는 파일은 덮어쓰지 않아요.
3. 화면에 나온 의존성 조각을 `build.gradle`에 직접 넣어요.
4. 끄려면 `.teamai/local.json`에 `"archCheck": false`를 넣어요.
5. 자료실의 `teamai-arch-check.yml`은 예시예요. 실제 파일은 위 2번이 팀 패키지 이름으로 만들어 줘요.

## 화면 캡처

![카드의 아키텍처 검사 배지](../../design/screenshots/14-arch-check-light.png)

![N+1 의심 배지](../../design/screenshots/15-n-plus-one-light.png)
