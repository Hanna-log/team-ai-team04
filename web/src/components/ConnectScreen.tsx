import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { TeamCreated } from '../types';
import { PrivacyNotice } from './PrivacyNotice';
import { ErrorAlert, SecretBox, SuccessAlert } from './common';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Badge } from '@/components/ui/badge';
import { ThemeToggle } from '@/theme';
import { cn } from '@/lib/utils';

interface ConnectScreenProps {
  onConnect: (key: string) => Promise<void>;
  externalError?: string | null;
}

export function ConnectScreen({ onConnect, externalError }: ConnectScreenProps) {
  const [mode, setMode] = useState<'connect' | 'create'>('connect');
  const [keyInput, setKeyInput] = useState('');
  const [teamName, setTeamName] = useState('');
  const [createdTeam, setCreatedTeam] = useState<TeamCreated | null>(null);
  const [copied, setCopied] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  /** 삭제 예정 팀의 팀 키로 들어오려 했을 때 되살리기 단추를 보인다. */
  const [restorable, setRestorable] = useState(false);
  const [restored, setRestored] = useState<string | null>(null);

  async function handleConnectSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = keyInput.trim();
    if (!trimmed) {
      setError('팀 키 또는 기록 키를 입력해 주세요.');
      return;
    }
    setError(null);
    setRestorable(false);
    setRestored(null);
    setLoading(true);
    try {
      await onConnect(trimmed);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '키 확인 중 오류가 발생했습니다.');
      setRestorable(err instanceof ApiError && err.code === 'TEAM_DELETION_SCHEDULED');
    } finally {
      setLoading(false);
    }
  }

  async function handleRestore() {
    const trimmed = keyInput.trim();
    setError(null);
    setLoading(true);
    try {
      const team = await api.restoreTeam(trimmed);
      setRestorable(false);
      setRestored(team.name);
      await onConnect(trimmed);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀을 되살리지 못했습니다.');
    } finally {
      setLoading(false);
    }
  }

  async function handleCreateSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = teamName.trim();
    if (!trimmed) {
      setError('팀 이름을 입력해 주세요.');
      return;
    }
    setError(null);
    setLoading(true);
    try {
      const created = await api.createTeam(trimmed);
      setCreatedTeam(created);
      setTeamName('');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀을 만드는 중 오류가 발생했습니다.');
    } finally {
      setLoading(false);
    }
  }

  async function copyText(text: string) {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      setCopied(false);
    }
  }

  const displayError = error || externalError;

  const tabClass = (active: boolean) =>
    cn(
      'h-7 flex-1 rounded-sm px-3 text-base font-medium text-muted-foreground transition-colors focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
      active && 'bg-background text-foreground shadow-sm',
    );

  return (
    <main className="mx-auto flex min-h-screen max-w-2xl flex-col gap-4 px-4 py-10">
      <div className="flex justify-end">
        <ThemeToggle />
      </div>
      <div className="flex flex-col gap-2">
        <Badge variant="outline" className="font-mono">
          team-ai · 1단계 기록 수집 MVP
        </Badge>
        <h1 className="text-2xl font-semibold">팀의 코딩 에이전트 작업 기록을 한곳에서</h1>
        <p className="text-muted-foreground">
          별도 앱 설치 없이 저장소의 Claude Code 훅만으로 세션 기록을 모으고, 팀원별 요약·바뀐 파일·테스트 결과를
          확인할 수 있습니다.
        </p>
      </div>

      <Card>
        <CardContent className="flex flex-col gap-4">
          <div className="flex gap-1 rounded-md bg-muted p-1" role="tablist" aria-label="접속 방식 선택">
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'connect'}
              className={tabClass(mode === 'connect')}
              onClick={() => {
                setMode('connect');
                setError(null);
              }}
            >
              키로 들어가기
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'create'}
              className={tabClass(mode === 'create')}
              onClick={() => {
                setMode('create');
                setError(null);
              }}
            >
              새 팀 만들기
            </button>
          </div>

          {displayError && <ErrorAlert>{displayError}</ErrorAlert>}
          {restored && <SuccessAlert>{restored} 팀을 되살렸어요. 모든 키를 다시 쓸 수 있어요.</SuccessAlert>}
          {mode === 'connect' && restorable && (
            <Button type="button" variant="outline" className="self-start" disabled={loading} onClick={handleRestore}>
              {loading ? '되살리는 중…' : '이 팀 되살리기'}
            </Button>
          )}

          {mode === 'connect' ? (
            <form key="connect-form" onSubmit={handleConnectSubmit} className="flex flex-col gap-3">
              <div className="flex flex-col gap-1.5">
                <Label htmlFor="connect-key">팀 키 또는 기록 키</Label>
                <Input
                  id="connect-key"
                  type="password"
                  className="font-mono"
                  value={keyInput}
                  onChange={(e) => setKeyInput(e.target.value)}
                  placeholder="tai_t_... (팀 키) 또는 tai_m_... (기록 키)"
                  autoComplete="off"
                />
              </div>
              <p className="text-sm text-muted-foreground">
                팀 키로 들어가면 팀원을 추가하고 기록 키를 발급할 수 있으며, 기록 키로 들어가면 기록 연결 확인과 팀
                타임라인을 볼 수 있습니다.
              </p>
              <Button type="submit" disabled={loading}>
                {loading ? '확인 중…' : '접속하기'}
              </Button>
            </form>
          ) : createdTeam ? (
            <div className="flex flex-col gap-3">
              <SuccessAlert>
                <strong>{createdTeam.name}</strong> 팀이 만들어졌습니다. 아래 팀 키는 지금 한 번만 표시되니 안전한 곳에
                보관해 주세요.
              </SuccessAlert>
              <SecretBox
                label="팀 키 (1회 표시)"
                value={createdTeam.teamKey}
                actions={
                  <>
                    <Button type="button" variant="outline" onClick={() => copyText(createdTeam.teamKey)}>
                      {copied ? '복사됨' : '팀 키 복사'}
                    </Button>
                    <Button type="button" onClick={() => onConnect(createdTeam.teamKey)}>
                      이 팀 키로 바로 들어가기
                    </Button>
                  </>
                }
              />
            </div>
          ) : (
            <form key="create-form" onSubmit={handleCreateSubmit} className="flex flex-col gap-3">
              <div className="flex flex-col gap-1.5">
                <Label htmlFor="create-team-name">팀 이름</Label>
                <Input
                  id="create-team-name"
                  type="text"
                  maxLength={100}
                  value={teamName}
                  onChange={(e) => setTeamName(e.target.value)}
                  placeholder="예: 캡스톤 3팀"
                />
              </div>
              <p className="text-sm text-muted-foreground">
                팀을 만들면 팀원 추가와 기록 키 발급에 쓰는 팀 키(<code className="font-mono">tai_t_...</code>)가 한 번 발급됩니다.
              </p>
              <Button type="submit" disabled={loading}>
                {loading ? '생성 중…' : '팀 만들기'}
              </Button>
            </form>
          )}
        </CardContent>
      </Card>

      <PrivacyNotice />
    </main>
  );
}
