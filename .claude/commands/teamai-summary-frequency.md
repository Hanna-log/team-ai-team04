---
description: team-ai 요약 횟수 보기·바꾸기 (every 답변마다 · reduced 줄이기 · minimal 최소)
argument-hint: "[every | reduced | minimal]"
allowed-tools: Bash(bash .teamai/hooks/summary-frequency.sh:*)
---
아래 명령을 Bash로 한 번만 실행하고, 출력 한 줄을 사용자에게 그대로 알려 주세요. 다른 작업은 하지 마세요.

bash .teamai/hooks/summary-frequency.sh $ARGUMENTS
