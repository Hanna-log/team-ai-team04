# 0011: IntelliJ 확장은 별도 Gradle 빌드, Java, zip 배포

## 상황
팀원 모두 IntelliJ를 쓰지만 AI를 쓰지 않는 팀원은 겹침 경고를 못 받고, git 명령 없이 고치는 중인 파일은 서버에 잡히지 않는다.

## 결정
- 확장은 `ide/intellij/`에 **별도 Gradle 빌드**(자체 `settings.gradle`)로 둔다. 서버 빌드(`./gradlew build`)에는 들어가지 않고 `./gradlew -p ide/intellij buildPlugin`으로 따로 만든다.
- 언어는 **Java**(서버와 같음), IntelliJ Platform Gradle Plugin 2.x, 대상은 IntelliJ IDEA **2025.3 이상**.
- 구조: 판단 로직(`core`: 설정 읽기, working-now 해석, 띠 문구, 상태 문구, 편집 모으기, 경로 걸러내기)은 플랫폼 없이 JUnit으로 시험한다. IntelliJ 부품(에디터 배너, 상태 표시줄 위젯, 문서 리스너, 프로젝트 서비스)은 얇게 core를 부른다.
- 서버와는 기존 API만 쓴다: 읽기는 `GET /api/teams/{teamId}/working-now`, 보내기는 `POST /v1/events`의 `HumanWork`(`sessionId = ide-editing`, `agent = intellij`). 팀 ID와 '나'(팀원 ID)는 기존 `GET /api/me`로 얻는다.
- 키·서버 주소는 훅과 같은 `.teamai/key`, `.teamai/local.json`을 읽는다. 파일 내용은 보내지 않고 저장소 상대 경로만 보낸다.
- 배포는 처음엔 마켓플레이스 없이 **zip을 나눠 주고** "Install Plugin from Disk"로 설치한다.

## 결과
- 서버는 `human_editing` 스냅숏을 git 스냅숏과 따로 두고 짧은 유효 시간(5분)으로 합친다. 편집 중 보고는 팀 기록 줄이 되지 않는다.
- 마켓플레이스 등록·자동 업데이트는 나중 결정으로 남긴다.
