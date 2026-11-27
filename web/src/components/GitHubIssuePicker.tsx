import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { GitHubIssue, GitHubIssueSettings, WorkCard } from '../types';
import { ErrorAlert } from './common';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

interface Props {
  teamId: string;
  accessKey: string;
  cards: WorkCard[];
  onConnected: (card: WorkCard) => void;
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

function IssueForm({ teamId, accessKey, cards, onConnected }: Props) {
  const [settings, setSettings] = useState<GitHubIssueSettings | null>(null);
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<GitHubIssue[] | null>(null);
  const [selected, setSelected] = useState<GitHubIssue | null>(null);
  const [cardId, setCardId] = useState('');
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

  async function search(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    setNotice(null);
    setSelected(null);
    setResults(null);
    try {
      const found = await api.searchGitHubIssues(teamId, query, accessKey);
      setResults(found);
      if (found.length === 1) setSelected(found[0]);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'GitHub 이슈를 검색하지 못했습니다.');
    } finally {
      setBusy(false);
    }
  }

  async function connect() {
    if (!selected) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const card = await api.connectGitHubIssue(teamId, selected, cardId || null, accessKey);
      onConnected(card);
      setNotice(`GitHub 이슈 #${selected.number}를 작업 카드 #${card.number}에 연결했습니다.`);
      setSelected(null);
      setCardId('');
      setResults(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'GitHub 이슈를 작업 카드에 연결하지 못했습니다.');
    } finally {
      setBusy(false);
    }
  }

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
        <form onSubmit={search} className="flex flex-col gap-2">
          <Label htmlFor="github-issue-query">이슈 제목 검색 또는 GitHub 이슈 URL</Label>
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
          <legend className="font-medium">열린 이슈</legend>
          {results.map((issue) => (
            <label key={issue.id} className="flex items-start gap-2">
              <input type="radio" name="github-issue" className="mt-1" checked={selected?.id === issue.id}
                onChange={() => setSelected(issue)} />
              <span>#{issue.number} {issue.title}</span>
            </label>
          ))}
          <Label htmlFor="github-issue-card">연결할 작업 카드</Label>
          <select id="github-issue-card" className="rounded-lg border border-input bg-background p-1.5"
            value={cardId} onChange={(event) => setCardId(event.target.value)}>
            <option value="">새 작업 카드로 가져오기</option>
            {cards.filter((card) => !card.githubIssue).map((card) => (
              <option key={card.id} value={card.id}>#{card.number} {card.title}</option>
            ))}
          </select>
          <Button type="button" className="self-start" disabled={!selected || busy} onClick={() => void connect()}>
            {cardId ? '기존 카드에 연결' : '작업 카드로 가져오기'}
          </Button>
        </fieldset>
      )}
    </div>
  );
}
