import type { RuleFinding } from '@/types';

const KIND_LABEL: Record<RuleFinding['kind'], string> = {
  invisible: '보이지 않는 문자',
  comment: 'HTML 주석 안 명령',
  override: '이전 지시 무시',
  exfiltration: '비밀값 밖으로 보내기',
  concealment: '팀원에게 숨기라는 지시',
  base64: '아주 긴 base64 덩어리',
};

const INVISIBLE = /[​-‍⁠﻿‪-‮⁦-⁩]|\uDB40[\uDC00-\uDC7F]/g;

/** 보이지 않는 문자를 ⟨U+200B⟩처럼 눈에 보이게 바꾼다. */
export function revealInvisible(text: string): string {
  return text.replace(INVISIBLE, (ch) => {
    const cp = ch.codePointAt(0) ?? 0;
    return `⟨U+${cp.toString(16).toUpperCase().padStart(4, '0')}⟩`;
  });
}

/** 숨은 지시 의심 목록: 줄 번호와 무엇이 있는지. */
export function RuleFindings({ findings }: { findings: RuleFinding[] }) {
  if (findings.length === 0) return null;
  return (
    <ul aria-label="숨은 지시 의심 위치" className="flex flex-col gap-1 text-xs">
      {findings.map((f, i) => (
        <li key={i} className="flex flex-wrap items-baseline gap-x-2">
          <span className="font-mono text-muted-foreground">{f.line}번째 줄</span>
          <span className="font-medium">{KIND_LABEL[f.kind] ?? f.kind}</span>
          <code className="font-mono break-all">{f.excerpt}</code>
        </li>
      ))}
    </ul>
  );
}
