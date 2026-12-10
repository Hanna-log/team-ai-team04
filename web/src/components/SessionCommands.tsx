import { useState } from 'react';
import { CommandLine } from './common';

export const SESSION_START_COMMAND = 'bash .teamai/run.sh';
export const SESSION_CONTINUE_COMMAND = 'bash .teamai/run.sh --continue';

/**
 * 내 세션 시작 명령(시작·이어하기). .teamai/run.sh가 내 에이전트를 골라 AI를 연다. 작업 모델 옵션은 붙이지 않는다.
 * AI 이름을 생략하면 웹에 등록된 내 에이전트(또는 하나만 깔린 AI)로 연다.
 */
export function SessionCommands({ title = '내 세션 시작 명령' }: { title?: string }) {
  const [copied, setCopied] = useState<string | null>(null);

  async function copy(command: string) {
    try {
      await navigator.clipboard.writeText(command);
      setCopied(command);
      window.setTimeout(() => setCopied((c) => (c === command ? null : c)), 2000);
    } catch {
      setCopied(null);
    }
  }

  return (
    <section aria-label={title} className="flex flex-col gap-1.5 rounded-md border p-3">
      <strong className="text-sm font-semibold">{title}</strong>
      <p className="text-sm text-muted-foreground">
        저장소 맨 위에서 실행하면 내 에이전트로 AI를 열어요. 작업 모델은 내 기본값이나 /model로 고른 값 그대로예요.
      </p>
      <div className="flex flex-col gap-1">
        <span className="text-xs text-muted-foreground">시작</span>
        <CommandLine command={SESSION_START_COMMAND} copied={copied === SESSION_START_COMMAND}
          onCopy={() => void copy(SESSION_START_COMMAND)} />
        <span className="mt-1 text-xs text-muted-foreground">이어하기(마지막 세션)</span>
        <CommandLine command={SESSION_CONTINUE_COMMAND} copied={copied === SESSION_CONTINUE_COMMAND}
          onCopy={() => void copy(SESSION_CONTINUE_COMMAND)} />
      </div>
      <p className="text-xs text-muted-foreground">
        다른 AI로 열려면 뒤에 <code className="font-mono">claude</code>·<code className="font-mono">codex</code>·<code className="font-mono">agy</code>를 붙여요. Windows는 Git Bash에서 실행해요.
      </p>
    </section>
  );
}
