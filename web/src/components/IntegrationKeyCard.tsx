import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { formatShortTime } from '../format';
import type { IntegrationKey } from '../types';
import { ErrorAlert, HelpLink, Mono, SecretBox } from './common';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

interface IntegrationKeyCardProps {
  teamId: string;
  teamKey: string;
}

/** 연동 키(GitHub Action용): PR 요약 읽기와 리뷰 보내기만 되는 키. 팀 키로만 발급·폐기하고 원문은 발급 때 한 번만 보인다. */
export function IntegrationKeyCard({ teamId, teamKey }: IntegrationKeyCardProps) {
  const [state, setState] = useState<IntegrationKey | null>(null);
  const [fresh, setFresh] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [copied, setCopied] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api
      .getIntegrationKey(teamId, teamKey)
      .then(setState)
      .catch(() => {
        setState(null);
        setError('연동 키 상태를 읽지 못했어요. 화면을 새로고침해 주세요.');
      });
  }, [teamId, teamKey]);

  async function issue() {
    // 다시 발급하면 GitHub 시크릿에 넣어 둔 지금 키가 바로 막힌다. 되돌릴 수 없으니 한 번 묻는다.
    if (state?.active && !window.confirm('연동 키를 다시 발급할까요? 지금 연동 키는 바로 쓸 수 없게 됩니다.')) return;
    setBusy(true);
    setError(null);
    try {
      const got = await api.issueIntegrationKey(teamId, teamKey);
      setFresh(got.key);
      setState({ ...got, key: null });
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '연동 키를 발급하지 못했습니다.');
    } finally {
      setBusy(false);
    }
  }

  async function revoke() {
    if (!window.confirm('연동 키를 폐기할까요? GitHub Action이 바로 PR 요약을 읽지 못하게 됩니다.')) return;
    setBusy(true);
    setError(null);
    try {
      await api.revokeIntegrationKey(teamId, teamKey);
      setFresh(null);
      setState({ active: false, keyPrefix: null, issuedAt: null, key: null });
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '연동 키를 폐기하지 못했습니다.');
    } finally {
      setBusy(false);
    }
  }

  async function copy(value: string) {
    try {
      await navigator.clipboard.writeText(value);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  return (
    <Card role="region" aria-label="연동 키(GitHub Action용)">
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">연동 키(GitHub Action용)</h2>
        </CardTitle>
        <CardDescription>
          GitHub 시크릿 <Mono className="text-xs">TEAMAI_INTEGRATION_KEY</Mono>에 넣어요(팀 키 말고 이 키) ·{' '}
          <HelpLink doc="github">도움말</HelpLink>
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        {error && <ErrorAlert>{error}</ErrorAlert>}
        {fresh ? (
          <SecretBox
            label="새 연동 키"
            value={fresh}
            actions={
              <Button type="button" variant="outline" onClick={() => copy(fresh)}>
                {copied ? '복사됨' : '키 복사'}
              </Button>
            }
          />
        ) : (
          state?.active && (
            <p className="text-sm text-muted-foreground">
              쓰는 중: <Mono className="text-xs">{state.keyPrefix}…</Mono>
              {state.issuedAt ? ` · ${formatShortTime(state.issuedAt)} 발급` : ''}
            </p>
          )
        )}
        <div className="flex gap-2">
          <Button type="button" variant="outline" disabled={busy} onClick={issue}>
            {state?.active ? '연동 키 재발급' : '연동 키 발급'}
          </Button>
          {state?.active && (
            <Button type="button" variant="ghost" disabled={busy} onClick={revoke}>
              폐기
            </Button>
          )}
        </div>
      </CardContent>
    </Card>
  );
}
