import { useEffect, useState } from 'react';
import type { StructuredSummary } from '../types';

/**
 * 요약을 고치면 같은 화면에 떠 있는 그 세션의 다른 요약 칸(계획판 카드, 카드 활동, 팀 기록 목록·상세)도
 * 새로고침 없이 바로 바뀌게 하는 알림. 서버 값은 하나라서, 다시 불러오면 어느 화면이든 같은 내용이 나온다.
 */
const EVENT = 'teamai:summary-edited';

export interface LiveSummary {
  structured: StructuredSummary | null | undefined;
  summary: string | null;
}

interface SummaryEditedDetail extends LiveSummary {
  sessionPk: string;
}

/** 저장에 성공한 요약을 화면 전체에 알린다. */
export function announceSummaryEdit(sessionPk: string, next: LiveSummary) {
  window.dispatchEvent(new CustomEvent<SummaryEditedDetail>(EVENT, { detail: { sessionPk, ...next } }));
}

/**
 * 세션 요약의 지금 값: 화면에서 고친 값이 있으면 그것, 없으면 받은 값.
 * 받은 값이 바뀌면(다시 불러옴) 그때는 서버 값을 따른다.
 */
export function useLiveSummary(sessionPk: string, structured: StructuredSummary | null | undefined, summary: string | null): LiveSummary {
  const [edited, setEdited] = useState<SummaryEditedDetail | null>(null);
  const [base, setBase] = useState<LiveSummary>({ structured, summary });

  if (base.structured !== structured || base.summary !== summary) {
    setBase({ structured, summary });
    setEdited(null);
  }

  useEffect(() => {
    const onEdited = (e: Event) => {
      const detail = (e as CustomEvent<SummaryEditedDetail>).detail;
      if (detail.sessionPk === sessionPk) setEdited(detail);
    };
    window.addEventListener(EVENT, onEdited);
    return () => window.removeEventListener(EVENT, onEdited);
  }, [sessionPk]);

  return edited && edited.sessionPk === sessionPk ? { structured: edited.structured, summary: edited.summary } : { structured, summary };
}
