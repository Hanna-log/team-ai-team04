# 백엔드 버그 재현 Markdown

Git과 Python 3.8 이상이 설치된 team-ai 체크아웃에서 실행합니다.

```sh
./templates/bug-repro/bug-repro
./templates/bug-repro/bug-repro > bug-repro.md
```

재현 단계, 기대 결과, 실제 결과, 환경을 차례로 입력합니다. 각 항목을 마치려면
빈 줄에서 Enter를 누릅니다. 환경에는 재현에 필요한 실행 환경과 버전을 적습니다.
테스트 데이터 세트 이름과 요청 ID는 한 줄로 입력하며, 빈 줄에서 Enter를 누르면
건너뜁니다. 데이터 세트 버전은 `baseline@v1`이나 `comments-100:v1`로 적을 수 있습니다.
요청 ID에는 문자·숫자·밑줄·점·하이픈을 쓸 수 있습니다.

실행 파일이 들어 있는 체크아웃의 Git HEAD에서 커밋 SHA를 읽습니다. 입력은
이 저장소의 마스킹 규칙으로 처리하며, 연동 키도 가립니다. 비밀 값과 개인정보
입력은 피하고, 출력 내용을 확인한 뒤 GitHub 이슈 본문에 붙여 넣으세요.

```sh
python3 templates/bug-repro/test_bug_repro.py
```
