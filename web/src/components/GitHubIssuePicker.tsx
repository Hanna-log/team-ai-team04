import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError, EVERYONE } from '../api';
import type { GitHubIssue, GitHubIssueSettings, MemberInfo, WorkCard } from '../types';
import { ErrorAlert } from './common';
import { AppSelect } from '@/components/ui/app-select';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { isIdleIssue, issueMatchesWho, NOBODY } from '../issueCards';

interface Props {
  teamId: string;
  accessKey: string;
  cards: WorkCard[];
  onConnected: (card: WorkCard) => void;
  /** 한꺼번에 가져온 뒤 계획판 카드 목록을 다시 불러온다. */
  onImported?: () => void | Promise<void>;
  /** 개인 키로 들어온 내 팀원 ID. 가져올 담당자의 처음 값이 나다. */
  myMemberId?: string;
  /** 지금 팀원(담당자 한꺼번에 지정 후보). */
  members?: MemberInfo[];
  /** 담당자를 한꺼번에 바꾼 카드들. */
  onAssigned?: (cards: WorkCard[]) => void;
}

/** 이슈·카드 목록을 한 쪽에 보이는 개수. */
const PAGE_SIZE = 10;

function Pager({ page, total, onPage, label }: { page: number; total: number; onPage: (page: number) => void; label: string }) {
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  if (pages <= 1) return null;
  return (
    <nav aria-label={`${label} 쪽`} className="flex flex-wrap items-center gap-1">
      <Button type="button" size="sm" variant="ghost" disabled={page <= 0} onClick={() => onPage(page - 1)}>이전</Button>
      {Array.from({ length: pages }, (_, i) => (
        <Button key={i} type="button" size="sm" variant={i === page ? 'default' : 'ghost'}
          aria-current={i === page ? 'page' : undefined} onClick={() => onPage(i)}>{i + 1}</Button>
      ))}
      <Button type="button" size="sm" variant="ghost" disabled={page >= pages - 1} onClick={() => onPage(page + 1)}>다음</Button>
    </nav>
  );
}

export function GitHubIssuePicker(props: Props) {
  const [open, setOpen] = useState(false);
  return (
    <Card size="sm">
      <CardHeader>
        <CardTitle>
          <Button
            type="button"
            variant="outline"
            aria-expanded={open}
            aria-controls="github-issue-picker"
            onClick={() => setOpen(!open)}
          >
            GitHub 이슈 가져오기
          </Button>
        </CardTitle>
      </CardHeader>
      {open && (
        <CardContent id="github-issue-picker">
          <IssueForm {...props} />
        </CardContent>
      )}
    </Card>
  );
}

function IssueForm({ teamId, accessKey, cards, onConnected, onImported, myMemberId, members = [], onAssigned }: Props) {
  const [settings, setSettings] = useState<GitHubIssueSettings | null>(null);
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<GitHubIssue[] | null>(null);
  const [page, setPage] = useState(0);
  const [checked, setChecked] = useState<Set<number>>(new Set());
  const [cardId, setCardId] = useState('');
  const [who, setWho] = useState(() => (members.some((m) => m.id === myMemberId && m.githubLogin) ? myMemberId! : ''));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    api.githubIssueSettings(teamId, accessKey).then(
      (value) => { if (active) setSettings(value); },
      (err) => { if (active) setError(err instanceof ApiError ? err.message : 'GitHub 설정을 불러오지 못했습니다.'); },
    );
    return () => { active = false; };
  }, [teamId, accessKey]);

  /** 이미 카드가 있는 이슈 번호. */
  const carded = new Set(cards.filter((card) => card.githubIssue).map((card) => card.githubIssue!.number));

  async function run(task: () => Promise<void>, fallback: string) {
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await task();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : fallback);
    } finally {
      setBusy(false);
    }
  }

  function search(event: FormEvent) {
    event.preventDefault();
    void run(async () => {
      setResults(null);
      setChecked(new Set());
      setCardId('');
      const found = await api.searchGitHubIssues(teamId, query, accessKey);
      setResults(found);
      setPage(0);
      // 하나만 찾았으면(이슈 URL 검색 등) 바로 고른다.
      if (found.length === 1 && !carded.has(found[0].number)) setChecked(new Set([found[0].number]));
    }, 'GitHub 이슈를 검색하지 못했습니다.');
  }

  const whoOptions = [
    { value: '', label: '모든 담당자' },
    ...[...members].sort((a, b) => Number(b.id === myMemberId) - Number(a.id === myMemberId)).map((m) => ({
      value: m.id,
      label: (m.id === myMemberId ? `${m.name} (나)` : m.name) + (m.githubLogin ? '' : ' (GitHub 아이디 없음)'),
      disabled: !m.githubLogin,
    })),
    { value: EVERYONE, label: '공통' },
    { value: NOBODY, label: '담당자 없음' },
  ];
  const what = who === '' ? '열린 이슈' : `${whoOptions.find((o) => o.value === who)?.label ?? ''} 이슈`;
  const cancellable = cards.filter((c) => isIdleIssue(c) && issueMatchesWho(c.githubIssue!.assignees, who, members));

  function importWho() {
    void run(async () => {
      let result = { created: 0, existing: 0 };
      if (who === '') {
        result = await api.importGitHubIssues(teamId, 'all', accessKey);
      } else {
        const numbers = (await api.searchGitHubIssues(teamId, '', accessKey))
          .filter((i) => issueMatchesWho(i.assignees, who, members)).map((i) => i.number);
        if (numbers.length > 0) result = await api.importGitHubIssues(teamId, 'selected', accessKey, numbers);
      }
      await onImported?.();
      setNotice(result.created + result.existing === 0
        ? `가져올 ${what}가 없습니다.`
        : `${what} ${result.created}개를 카드로 가져왔습니다.`
          + (result.existing > 0 ? ` 이미 카드가 있는 ${result.existing}개는 건너뛰었습니다.` : ''));
    }, 'GitHub 이슈를 한꺼번에 가져오지 못했습니다.');
  }

  function cancelWho() {
    void run(async () => {
      const { hidden } = await api.cancelGitHubImport(teamId, cancellable.map((c) => c.id), accessKey);
      await onImported?.();
      setNotice(`${what} ${hidden}개를 계획판에서 뺐습니다. GitHub 이슈는 그대로이고, 다시 가져올 수 있어요.`);
    }, '가져오기를 취소하지 못했습니다.');
  }

  function importChecked() {
    const numbers = [...checked];
    if (numbers.length === 0) return;
    void run(async () => {
      if (numbers.length === 1 && cardId) {
        const issue = results?.find((i) => i.number === numbers[0]);
        if (!issue) return;
        const card = await api.connectGitHubIssue(teamId, issue, cardId, accessKey);
        onConnected(card);
        setNotice(`GitHub 이슈 #${issue.number}를 작업 카드 #${card.number}에 연결했습니다.`);
      } else {
        const result = await api.importGitHubIssues(teamId, 'selected', accessKey, numbers);
        await onImported?.();
        setNotice(`고른 이슈 ${result.created}개를 새 카드로 가져왔습니다.`
          + (result.existing > 0 ? ` 이미 카드가 있는 ${result.existing}개는 건너뛰었습니다.` : ''));
      }
      setChecked(new Set());
      setCardId('');
    }, 'GitHub 이슈를 작업 카드로 가져오지 못했습니다.');
  }

  function toggle(number: number) {
    setChecked((prev) => {
      const next = new Set(prev);
      if (next.has(number)) next.delete(number); else next.add(number);
      return next;
    });
  }

  const shown = results?.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE) ?? [];
  const selectable = shown.filter((issue) => !carded.has(issue.number));
  const pageAllChecked = selectable.length > 0 && selectable.every((issue) => checked.has(issue.number));

  return (
    <div className="flex flex-col gap-3 text-sm">
      {error && <ErrorAlert>{error}</ErrorAlert>}
      {notice && <p role="status">{notice}</p>}
      {!settings && !error && <p role="status">GitHub 설정을 불러오는 중입니다…</p>}
      {settings && !settings.repository && <p>팀에 등록된 GitHub 저장소가 없습니다.</p>}
      {settings?.repository && (
        <div className="flex flex-wrap items-center gap-3">
          <span className="font-mono">{settings.repository}</span>
          {settings.newIssueUrl && (
            <a className="font-medium underline" href={settings.newIssueUrl} target="_blank" rel="noreferrer">
              GitHub에서 새 이슈 만들기
            </a>
          )}
        </div>
      )}
      {settings?.repository && !settings.ready && <p>이슈를 가져오려면 서버에 GitHub 이슈 읽기 권한을 설정해 주세요.</p>}
      {settings?.ready && (
        <div className="flex flex-col gap-2">
          <Label htmlFor="github-import-who">담당자별로 가져오기</Label>
          <div className="flex flex-wrap items-center gap-2">
            <AppSelect id="github-import-who" className="w-auto min-w-40" value={who} disabled={busy} onValueChange={setWho} options={whoOptions} />
            <Button type="button" disabled={busy} onClick={importWho}>이슈 가져오기</Button>
            <Button type="button" variant="outline" disabled={busy || cancellable.length === 0} onClick={cancelWho}>
              시작 안 한 {cancellable.length}개 가져오기 취소
            </Button>
          </div>
          <p className="text-xs text-muted-foreground">
            취소하면 계획판에서만 빠지고 GitHub 이슈는 그대로예요. 진행 중인 이슈는 빠지지 않고, 취소한 이슈도 작업을 시작하면 다시 나타나요.
          </p>
        </div>
      )}
      {settings?.ready && (
        <form onSubmit={search} className="flex flex-col gap-2">
          <Label htmlFor="github-issue-query">이슈 제목 검색 또는 GitHub 이슈 URL (비우고 검색하면 열린 이슈 전체)</Label>
          <div className="flex gap-2">
            <Input id="github-issue-query" value={query} disabled={busy} maxLength={240}
              onChange={(event) => setQuery(event.target.value)} />
            <Button type="submit" disabled={busy}>검색</Button>
          </div>
        </form>
      )}
      {busy && <p role="status">GitHub 이슈를 확인하는 중입니다…</p>}
      {results?.length === 0 && <p role="status">일치하는 열린 이슈가 없습니다.</p>}
      {results && results.length > 0 && (
        <fieldset className="flex flex-col gap-2" disabled={busy}>
          <legend className="font-medium">열린 이슈 {results.length}개</legend>
          <label className="flex items-center gap-2 text-xs text-muted-foreground">
            <input type="checkbox" checked={pageAllChecked} disabled={selectable.length === 0}
              onChange={() => setChecked((prev) => {
                const next = new Set(prev);
                selectable.forEach((issue) => (pageAllChecked ? next.delete(issue.number) : next.add(issue.number)));
                return next;
              })} />
            이 쪽 모두 고르기
          </label>
          {shown.map((issue) => (
            <label key={issue.id} className="flex items-start gap-2">
              <input type="checkbox" className="mt-1" checked={checked.has(issue.number)}
                disabled={carded.has(issue.number)} onChange={() => toggle(issue.number)} />
              <span>
                #{issue.number} {issue.title}
                <span className="text-xs text-muted-foreground">
                  {' '}· {issue.assignees.length > 0 ? issue.assignees.join(', ') : '담당자 없음'}
                  {carded.has(issue.number) && ' · 카드 있음'}
                </span>
              </span>
            </label>
          ))}
          <Pager page={page} total={results.length} onPage={setPage} label="열린 이슈" />
          {checked.size === 1 && (
            <>
              <Label htmlFor="github-issue-card">연결할 작업 카드</Label>
              <AppSelect id="github-issue-card" value={cardId} onValueChange={setCardId}
                options={[
                  { value: '', label: '새 작업 카드로 가져오기' },
                  ...cards.filter((card) => !card.githubIssue).map((card) => ({ value: card.id, label: `#${card.number} ${card.title}` })),
                ]} />
            </>
          )}
          <Button type="button" className="self-start" disabled={checked.size === 0 || busy} onClick={importChecked}>
            {checked.size === 1 && cardId ? '기존 카드에 연결' : `고른 이슈 ${checked.size}개 카드로 가져오기`}
          </Button>
        </fieldset>
      )}
      {settings?.ready && (
        <BulkAssign teamId={teamId} accessKey={accessKey} cards={cards} members={members} busy={busy} run={run}
          onAssigned={(updated, name) => {
            onAssigned?.(updated);
            setNotice(`카드 ${updated.length}장의 담당자를 ${name ?? '없음'}(으)로 바꿨습니다. GitHub 이슈에도 반영했어요.`);
          }} />
      )}
    </div>
  );
}

/** 담당자 없는 GitHub 이슈 카드를 여러 장 골라 담당자를 한꺼번에 지정한다(GitHub 이슈 담당자도 같이 바뀐다). */
function BulkAssign({ teamId, accessKey, cards, members, busy, run, onAssigned }: {
  teamId: string;
  accessKey: string;
  cards: WorkCard[];
  members: MemberInfo[];
  busy: boolean;
  run: (task: () => Promise<void>, fallback: string) => Promise<void>;
  onAssigned: (cards: WorkCard[], name: string | null) => void;
}) {
  const [page, setPage] = useState(0);
  const [checked, setChecked] = useState<Set<string>>(new Set());
  const [memberId, setMemberId] = useState('');
  const open = cards
    .filter((card) => card.githubIssue && card.githubIssue.state === 'open' && card.githubIssue.assignees.length === 0)
    .sort((a, b) => a.githubIssue!.number - b.githubIssue!.number);
  if (open.length === 0) return null;
  const shown = open.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE);
  const pageAllChecked = shown.every((card) => checked.has(card.id));
  const withLogin = members.filter((m) => m.githubLogin);

  function assign() {
    const ids = open.filter((card) => checked.has(card.id)).map((card) => card.id);
    if (ids.length === 0 || !memberId) return;
    void run(async () => {
      const updated = await api.assignGitHubCards(teamId, ids, memberId, accessKey);
      setChecked(new Set());
      setPage(0);
      onAssigned(updated, memberId === EVERYONE ? '공통' : (members.find((m) => m.id === memberId)?.name ?? null));
    }, '담당자를 한꺼번에 바꾸지 못했습니다.');
  }

  return (
    <fieldset className="flex flex-col gap-2 border-t pt-3" disabled={busy}>
      <legend className="font-medium">담당자 없는 이슈 카드 {open.length}장 · 담당자 한꺼번에 지정</legend>
      <label className="flex items-center gap-2 text-xs text-muted-foreground">
        <input type="checkbox" checked={pageAllChecked}
          onChange={() => setChecked((prev) => {
            const next = new Set(prev);
            shown.forEach((card) => (pageAllChecked ? next.delete(card.id) : next.add(card.id)));
            return next;
          })} />
        이 쪽 모두 고르기
      </label>
      {shown.map((card) => (
        <label key={card.id} className="flex items-start gap-2">
          <input type="checkbox" className="mt-1" checked={checked.has(card.id)}
            onChange={() => setChecked((prev) => {
              const next = new Set(prev);
              if (next.has(card.id)) next.delete(card.id); else next.add(card.id);
              return next;
            })} />
          <span>#{card.githubIssue!.number} {card.title}</span>
        </label>
      ))}
      <Pager page={page} total={open.length} onPage={setPage} label="담당자 없는 카드" />
      <div className="flex flex-wrap items-end gap-2">
        <div className="flex min-w-48 flex-col gap-1.5">
          <Label htmlFor="github-bulk-assignee">담당자</Label>
          <AppSelect id="github-bulk-assignee" value={memberId} onValueChange={setMemberId}
            options={[
              { value: '', label: '팀원 고르기' },
              { value: EVERYONE, label: '공통 (팀원 모두)', disabled: withLogin.length < members.length },
              ...members.map((m) => ({
                value: m.id,
                label: m.githubLogin ? `${m.name} (${m.githubLogin})` : `${m.name} (GitHub 아이디 없음)`,
                disabled: !m.githubLogin,
              })),
            ]} />
        </div>
        <Button type="button" disabled={checked.size === 0 || !memberId || busy} onClick={assign}>
          고른 {checked.size}장 담당자 지정
        </Button>
      </div>
      {withLogin.length < members.length && (
        <p className="text-xs text-muted-foreground">GitHub 아이디가 없는 팀원은 설정 → AI별 요약 모델 카드에서 아이디를 넣으면 고를 수 있어요.</p>
      )}
    </fieldset>
  );
}
