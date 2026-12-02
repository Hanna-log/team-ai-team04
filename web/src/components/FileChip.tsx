import { createContext, useContext, type ReactNode } from 'react';
import { cn } from '@/lib/utils';

/** 파일 경로를 받아 "이 파일의 기록"(그 파일로 거른 검색 화면)을 연다. App이 내려 준다. */
export const FileHistoryContext = createContext<((path: string) => void) | null>(null);

interface FileChipProps {
  path: string;
  /** 보이는 글자(기본은 경로 전체). 예: 파일 이름만 */
  children?: ReactNode;
  className?: string;
}

/**
 * 고정폭 파일 칩. "이 파일의 기록"을 열 수 있으면 단추가 되어 누르면 그 파일로 거른 검색 화면으로 간다(팀 기록·홈 화면·카드 공통).
 * 단추 안에 놓이면 안 되므로 줄 전체가 단추인 곳에서는 쓰지 않는다.
 */
export function FileChip({ path, children, className }: FileChipProps) {
  const open = useContext(FileHistoryContext);
  const base = cn('font-mono text-sm break-all', className);
  if (!open) {
    return <code className={base}>{children ?? path}</code>;
  }
  return (
    <button
      type="button"
      title={`${path} — 이 파일의 기록 보기`}
      onClick={() => open(path)}
      className={cn(base, 'cursor-pointer text-left underline-offset-2 hover:text-emphasis hover:underline')}
    >
      <code className="font-[inherit]">{children ?? path}</code>
      <span className="sr-only"> 이 파일의 기록</span>
    </button>
  );
}
