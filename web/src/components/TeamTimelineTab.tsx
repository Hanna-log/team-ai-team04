import { useCallback, useEffect, useRef, useState } from 'react';
import { api, ApiError } from '../api';
import { agentLabel, eventLabel, formatDateTime, formatShortTime } from '../format';
import type { MeResponse, MemberInfo, SessionDetail, SessionItem, WorkFlow } from '../types';
import { ChevronDown, ChevronRight, EyeOff, GitCommitHorizontal } from 'lucide-react';
import { EmptyState, ErrorAlert, HelpLink, LeftBadge, Mono, isLeft } from './common';
import { FileChip } from './FileChip';
import { SignalNotice } from './SignalNotice';
import { type SummaryAutoFields } from './SessionSummary';
import { EditableSessionSummary, LiveSessionSummary } from './SummaryEditor';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Separator } from '@/components/ui/separator';
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group';
import { cn } from '@/lib/utils';

/** 팀 기록의 '직접 작업' 줄: AI 없이 팀원이 한 커밋. 펼치면 그 커밋이 바꾼 파일 목록이 보인다. */
function HumanWorkRow({ item, cardTitle, left }: { item: SessionItem; cardTitle: string | null; left: boolean }) {
  const [open, setOpen] = useState(false);
  const commit = item.commit!;
  const listId = `human-files-${item.id}`;
  return (
    <article
      aria-label={`${item.memberName} 직접 작업`}
      className="flex flex-col gap-2 rounded-md border border-dashed bg-card p-3"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex min-w-0 flex-wrap items-center gap-1.5">
          <strong className="shrink-0 whitespace-nowrap">{item.memberName}</strong>
          {left && <LeftBadge />}
          <Badge variant="outline">
            <GitCommitHorizontal aria-hidden="true" />
            {agentLabel('human')}
          </Badge>
          {commit.branch && <Mono className="text-xs">{commit.branch}</Mono>}
        </div>
        <span className="text-sm whitespace-nowrap text-muted-foreground">{formatShortTime(item.lastEventAt)}</span>
      </div>
      <p>{commit.message || '(커밋 메시지 없음)'}</p>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted-foreground">
        <span className="font-mono">{commit.hash}</span>
        <span>바뀐 파일 {item.changedFiles.length}개</span>
        {cardTitle && <span>카드: {cardTitle}</span>}
      </div>
      {item.changedFiles.length > 0 && (
        <>
          <Button
            type="button"
            variant="ghost"
            size="xs"
            className="self-start"
            aria-expanded={open}
            aria-controls={listId}
            onClick={() => setOpen((v) => !v)}
          >
            {open ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
            {open ? '파일 접기' : '파일 보기'}
          </Button>
          {open && (
            <ul id={listId} aria-label="바뀐 파일" className="flex flex-col gap-1">
              {item.changedFiles.map((path) => (
                <li key={path}>
                  <FileChip path={path} className="text-xs" />
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </article>
  );
}

interface TeamTimelineTabProps {
  me: MeResponse;
  accessKey: string;
  /** 나간 팀원까지(지난 기록의 '나간 팀원' 표시용) */
  members: MemberInfo[];
  /** 거르기 사람 목록: 지금 팀원만(서버가 거른 목록). 없으면 `members`에서 나간 팀원을 뺀다. */
  currentMembers?: MemberInfo[];
  initialSessionPk?: string | null;
}

export function TeamTimelineTab({ me, accessKey, members, currentMembers, initialSessionPk = null }: TeamTimelineTabProps) {
  const filterMembers = currentMembers ?? members.filter((m) => !m.removedAt);
  const [selectedMemberId, setSelectedMemberId] = useState<string | null>(null);
  const [sessions, setSessions] = useState<SessionItem[]>([]);
  const [selectedSessionPk, setSelectedSessionPk] = useState<string | null>(initialSessionPk);
  const [detail, setDetail] = useState<SessionDetail | null>(null);
  const [loadingList, setLoadingList] = useState(false);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [cardTitles, setCardTitles] = useState<Record<string, string>>({});
  const detailRef = useRef<HTMLDivElement>(null);

  /** 세션을 고른다. 좁은 화면에서는 자세히 칸이 목록 아래에 있어, 눌러도 바뀐 게 안 보이므로 그 칸으로 내려간다. */
  function selectSession(pk: string) {
    setSelectedSessionPk(pk);
    const wide = typeof window.matchMedia === 'function' && window.matchMedia('(min-width: 1024px)').matches;
    if (!wide) detailRef.current?.scrollIntoView?.({ block: 'start', behavior: 'smooth' });
  }

  useEffect(() => {
    let cancelled = false;
    api
      .listCards(me.team.id, accessKey)
      .then((cards) => {
        if (!cancelled && Array.isArray(cards)) setCardTitles(Object.fromEntries(cards.map((c) => [c.id, c.title])));
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [me.team.id, accessKey]);

  const autoFields = (s: SessionItem): SummaryAutoFields => ({
    cardTitle: s.cardId ? (cardTitles[s.cardId] ?? null) : null,
    fileCount: s.changedFiles.length,
    testsPassed: s.testsPassed,
    testsFailed: s.testsFailed,
    durationSeconds: s.durationSeconds,
    agent: s.agent,
  });

  useEffect(() => {
    if (initialSessionPk) {
      setSelectedMemberId(null);
      setSelectedSessionPk(initialSessionPk);
    }
  }, [initialSessionPk]);

  const loadSessions = useCallback(async () => {
    setLoadingList(true);
    setError(null);
    try {
      const list = await api.listSessions(me.team.id, accessKey, selectedMemberId, 50);
      setSessions(list);
      setSelectedSessionPk((current) => {
        if (current && (list.some((s) => s.id === current) || current === initialSessionPk)) return current;
        return list.find((s) => !s.commit)?.id ?? null;
      });
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '세션 목록을 불러오지 못했습니다.');
    } finally {
      setLoadingList(false);
    }
  }, [me.team.id, accessKey, selectedMemberId, initialSessionPk]);

  useEffect(() => {
    void loadSessions();
  }, [loadSessions]);

  useEffect(() => {
    if (!selectedSessionPk) {
      setDetail(null);
      return;
    }
    let cancelled = false;
    setLoadingDetail(true);
    api
      .getSessionDetail(selectedSessionPk, accessKey)
      .then((res) => {
        if (!cancelled) setDetail(res);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiError ? err.message : '세션 상세를 불러오지 못했습니다.');
        }
      })
      .finally(() => {
        if (!cancelled) setLoadingDetail(false);
      });
    return () => {
      cancelled = true;
    };
  }, [selectedSessionPk, accessKey]);

  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-xl font-semibold">팀 기록</h1>
      <Card size="sm">
        <CardContent className="flex flex-wrap items-center justify-between gap-2">
          <ToggleGroup
            aria-label="팀원 필터"
            variant="outline"
            size="sm"
            className="flex-wrap"
            value={[selectedMemberId ?? 'all']}
            onValueChange={(values: unknown[]) => {
              const next = values[0];
              if (typeof next === 'string') setSelectedMemberId(next === 'all' ? null : next);
            }}
          >
            <ToggleGroupItem value="all">전체 팀원</ToggleGroupItem>
            {filterMembers.map((m) => (
              <ToggleGroupItem key={m.id} value={m.id}>
                {m.name}
              </ToggleGroupItem>
            ))}
          </ToggleGroup>
          <Button type="button" variant="outline" size="sm" onClick={loadSessions} disabled={loadingList}>
            {loadingList ? '갱신 중…' : '새로고침'}
          </Button>
        </CardContent>
      </Card>

      {error && <ErrorAlert>{error}</ErrorAlert>}

      {sessions.length === 0 && !loadingList ? (
        <EmptyState>
          아직 팀 기록이 없어요. 팀원이 설정을 마치고 AI나 Git으로 작업하면 여기에 쌓여요.{' '}
          <HelpLink doc="getting-started">시작하기 도움말</HelpLink>
        </EmptyState>
      ) : (
        <div className="grid items-start gap-4 lg:grid-cols-5">
          <section className="flex flex-col gap-2 lg:col-span-2" aria-label="세션 목록">
            {sessions.map((s) => {
              if (s.commit) {
                return (
                  <HumanWorkRow
                    key={s.id}
                    item={s}
                    left={isLeft(members, s.memberId)}
                    cardTitle={s.cardId ? (cardTitles[s.cardId] ?? null) : null}
                  />
                );
              }
              const isSelected = s.id === selectedSessionPk;
              return (
                <button
                  key={s.id}
                  type="button"
                  aria-pressed={isSelected}
                  className={cn(
                    'flex flex-col gap-2 rounded-md border bg-card p-3 text-left transition-colors hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
                    isSelected && 'border-primary bg-accent hover:bg-accent',
                  )}
                  onClick={() => selectSession(s.id)}
                >
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex min-w-0 flex-wrap items-center gap-1.5">
                      <strong className="shrink-0 whitespace-nowrap">{s.memberName}</strong>
                      {isLeft(members, s.memberId) && <LeftBadge />}
                      <Badge variant="outline">{agentLabel(s.agent)}</Badge>
                      <Badge variant={s.closed ? 'secondary' : 'default'}>{s.closed ? '종료됨' : '진행 중'}</Badge>
                    </div>
                    <span className="text-sm whitespace-nowrap text-muted-foreground">{formatShortTime(s.lastEventAt)}</span>
                  </div>

                  <LiveSessionSummary
                    sessionPk={s.id}
                    structured={s.structured}
                    summary={s.summary}
                    auto={autoFields(s)}
                    expandable={false}
                    emptyText={s.closed ? '요약이 아직 없어요.' : '세션이 끝나면 요약이 붙어요.'}
                  />

                  <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted-foreground">
                    <span>프롬프트 {s.promptCount}회</span>
                    <span>도구 {s.toolCount}회</span>
                    <span>바뀐 파일 {s.changedFiles.length}개</span>
                    {(s.testsPassed > 0 || s.testsFailed > 0) && (
                      <span className="flex flex-wrap gap-1">
                        {s.testsPassed > 0 && <SignalNotice kind="check-passed" label={`통과 ${s.testsPassed}`} />}
                        {s.testsFailed > 0 && <SignalNotice kind="check-failed" label={`실패 ${s.testsFailed}`} />}
                      </span>
                    )}
                  </div>

                  {s.changedFiles.length > 0 && (
                    <div className="flex flex-wrap items-center gap-1">
                      {s.changedFiles.slice(0, 3).map((path) => (
                        <code key={path} className="rounded-sm bg-muted px-1.5 font-mono text-xs break-all">
                          {path}
                        </code>
                      ))}
                      {s.changedFiles.length > 3 && (
                        <span className="text-sm text-muted-foreground">+{s.changedFiles.length - 3}개</span>
                      )}
                    </div>
                  )}
                </button>
              );
            })}
          </section>

          <Card ref={detailRef} className="scroll-mt-4 lg:col-span-3" role="region" aria-label="세션 상세">
            <CardContent>
              {loadingDetail && !detail ? (
                <EmptyState>세션 상세를 불러오는 중입니다…</EmptyState>
              ) : !detail ? (
                <EmptyState>세션 목록에서 하나를 고르면 여기에 자세히 보여요.</EmptyState>
              ) : (
                <div className="flex flex-col gap-4">
                  <div className="flex flex-col gap-1">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <h2 className="text-lg font-semibold">{detail.session.memberName}의 세션</h2>
                      {isLeft(members, detail.session.memberId) && <LeftBadge />}
                      <Badge variant="outline">{agentLabel(detail.session.agent)}</Badge>
                      {detail.owner && <Badge variant="secondary">내 세션</Badge>}
                    </div>
                    <div className="font-mono text-sm break-all text-muted-foreground">
                      세션 ID: {detail.session.sessionId} · 시작 {formatDateTime(detail.session.startedAt)}
                      {detail.session.endedAt ? ` · 종료 ${formatDateTime(detail.session.endedAt)}` : ''}
                    </div>
                  </div>

                  <div className="rounded-md border bg-muted p-3">
                    <h3 className="text-sm font-semibold text-muted-foreground">세션 요약</h3>
                    {/* 내 세션(개인 키)이면 여기서도 요약을 고칠 수 있다. 고치면 왼쪽 목록 요약도 바로 바뀐다. */}
                    <EditableSessionSummary
                      key={detail.session.id}
                      className="mt-1"
                      sessionPk={detail.session.id}
                      structured={detail.session.structured}
                      summary={detail.session.summary}
                      canEdit={detail.owner}
                      accessKey={accessKey}
                      auto={autoFields(detail.session)}
                      emptyText="아직 저장된 요약이 없습니다."
                    />
                  </div>

                  {detail.events.some((ev) => ev.event === 'UserPromptSubmit') &&
                    !detail.events.some((ev) => Boolean(ev.prompt)) && (
                      <div className="flex items-start gap-2 rounded-md border border-dashed px-3 py-2 text-sm text-muted-foreground">
                        <EyeOff aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
                        <span>
                          원문 공유가 꺼져 있어 이 세션의 원문은 저장되지 않았습니다. 요약·바뀐 파일·테스트 결과만 표시됩니다.
                        </span>
                      </div>
                    )}

                  <Separator />

                  <div className="flex flex-col gap-1.5">
                    <h3 className="text-base font-semibold">바뀐 파일 ({detail.files.length})</h3>
                    {detail.files.length === 0 ? (
                      <p className="text-sm text-muted-foreground">이 세션에서 수정된 파일이 없습니다.</p>
                    ) : (
                      <ul className="flex flex-col divide-y">
                        {detail.files.map((f) => (
                          <li key={f.path} className="flex items-center justify-between gap-2 py-1.5">
                            <FileChip path={f.path} />
                            <span className="text-sm whitespace-nowrap text-muted-foreground">
                              {f.changeCount}회 변경 · {formatShortTime(f.lastChangedAt)}
                            </span>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>

                  <div className="flex flex-col gap-1.5">
                    <h3 className="text-base font-semibold">테스트 실행 ({detail.testRuns.length})</h3>
                    {detail.testRuns.length === 0 ? (
                      <p className="text-sm text-muted-foreground">감지된 테스트 실행 기록이 없습니다.</p>
                    ) : (
                      <ul className="flex flex-col divide-y">
                        {detail.testRuns.map((t, idx) => (
                          <li key={`${t.occurredAt}-${idx}`} className="flex items-center justify-between gap-2 py-1.5">
                            <div className="flex flex-wrap items-center gap-1.5">
                              <SignalNotice
                                kind={t.result === 'passed' ? 'check-passed' : 'check-failed'}
                                label={t.result === 'passed' ? '성공' : '실패'}
                              />
                              <Mono>{t.command}</Mono>
                            </div>
                            <span className="text-sm whitespace-nowrap text-muted-foreground">
                              {formatShortTime(t.occurredAt)}
                            </span>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>

                  {!detail.owner && <WorkFlowView flow={detail.workFlow ?? null} />}

                  {!detail.owner && detail.events.length === 0 ? (
                    <p className="text-sm text-muted-foreground">
                      자세한 이벤트 타임라인은 본인만 볼 수 있어요. 요약·바뀐 파일·테스트 결과로 확인해 주세요.
                    </p>
                  ) : (
                  <div className="flex flex-col gap-1.5">
                    <h3 className="text-base font-semibold">
                      {detail.owner ? `이벤트 타임라인 (${detail.events.length})` : `공유한 원문 (${detail.events.length})`}
                    </h3>
                    {(detail.timeUnitMinutes ?? 0) > 0 && (
                      <p className="text-sm text-muted-foreground">
                        {detail.session.memberName} 님이 활동 시각을 {unitLabel(detail.timeUnitMinutes ?? 0)} 단위로 묶어 보여 주도록 골랐어요.
                      </p>
                    )}
                    <ol className="flex flex-col border-l pl-3">
                      {detail.events.map((ev) => (
                        <li key={ev.id} className="flex flex-col gap-1.5 py-1.5">
                          <div className="flex flex-wrap items-center gap-1.5">
                            <Badge variant="outline">{eventLabel(ev.event)}</Badge>
                            {ev.toolName && <Badge variant="secondary">{ev.toolName}</Badge>}
                            {ev.filePath && <Mono>{ev.filePath}</Mono>}
                            {ev.testResult && (
                              <SignalNotice
                                kind={ev.testResult === 'passed' ? 'check-passed' : 'check-failed'}
                                label={`테스트 ${ev.testResult === 'passed' ? '성공' : '실패'}`}
                              />
                            )}
                            {ev.detail && <span className="text-sm text-muted-foreground">({ev.detail})</span>}
                            <span className="ml-auto font-mono text-sm text-muted-foreground">
                              {formatShortTime(ev.occurredAt)}
                            </span>
                          </div>
                          {ev.prompt && (
                            <div className="rounded-md border border-status-in-review/30 bg-status-in-review-bg p-2">
                              <span className="text-xs font-semibold text-status-in-review">
                                {detail.session.memberName} 님이 공유한 원문
                              </span>
                              <p className="mt-0.5 whitespace-pre-wrap">{ev.prompt}</p>
                            </div>
                          )}
                        </li>
                      ))}
                    </ol>
                  </div>
                  )}
                </div>
              )}
            </CardContent>
          </Card>
        </div>
      )}
    </div>
  );
}

/** 대화 한 줄 설명: "파일 2개 수정 · 테스트 3번 (실패 1)", 아무것도 없으면 "질문만". */
function turnLabel(t: WorkFlow['turns'][number]): string {
  const parts = [
    t.filesChanged > 0 ? `파일 ${t.filesChanged}개 수정` : '',
    t.testRuns > 0 ? `테스트 ${t.testRuns}번 (${t.testsFailed > 0 ? `실패 ${t.testsFailed}` : '통과'})` : '',
  ].filter(Boolean);
  return parts.length > 0 ? parts.join(' · ') : '질문만';
}

/** 처음에 보여 줄 대화 수. 나머지는 "모두 보기"로 편다. */
const FLOW_PREVIEW = 10;

/**
 * 다른 팀원 세션의 작업 흐름. 대화(질문 하나와 그 답)마다 파일을 고쳤는지·테스트를 돌렸는지만 순서대로 보여 준다. 시각·질문 내용·도구
 * 이름은 보여 주지 않는다(언제·몇 시간 작업했는지 드러나면 감시로 느껴지기 때문).
 */
function WorkFlowView({ flow }: { flow: WorkFlow | null }) {
  const [all, setAll] = useState(false);
  const turns = flow?.turns ?? [];
  const shown = all ? turns : turns.slice(0, FLOW_PREVIEW);
  return (
    <div className="flex flex-col gap-1.5">
      <h3 className="text-base font-semibold">작업 흐름{turns.length > 0 && ` (대화 ${turns.length}번)`}</h3>
      {turns.length === 0 ? (
        <p className="text-sm text-muted-foreground">아직 작업 기록이 없어요.</p>
      ) : (
        <>
          <ol aria-label="작업 흐름" className="flex flex-col gap-0.5 text-sm">
            {shown.map((t, i) => (
              <li key={i}>{i + 1}. 대화 · {turnLabel(t)}</li>
            ))}
          </ol>
          {turns.length > FLOW_PREVIEW && (
            <Button type="button" size="xs" variant="ghost" className="self-start" onClick={() => setAll(!all)}>
              {all ? '접기' : `모두 보기 (${turns.length - FLOW_PREVIEW}개 더)`}
            </Button>
          )}
        </>
      )}
      <p className="text-xs text-muted-foreground">대화마다 무엇을 했는지만 보여요. 시각·질문 내용·도구 이름은 본인만 봐요.</p>
    </div>
  );
}

/** 활동 시각 공개 단위(분)를 읽기 쉬운 말로. */
function unitLabel(minutes: number): string {
  return minutes % 60 === 0 ? `${minutes / 60}시간` : `${minutes}분`;
}
