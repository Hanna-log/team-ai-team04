import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { AlertSetting, MemberInfo } from '../types';
import { EmptyState, ErrorAlert, HelpLink, SuccessAlert } from './common';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

type AlertKind = 'overlap' | 'rules' | 'check' | 'mention';

const KINDS: readonly { kind: AlertKind; label: string; hint: string }[] = [
  { kind: 'overlap', label: '겹침', hint: '다른 팀원이 작업 중인 파일을 누군가 고치기 시작하면 원래 작업하던 팀원을 @로 불러요.' },
  { kind: 'rules', label: '규칙 승인 요청', hint: '공용 규칙 변경이 승인을 기다리면 바꾼 사람을 뺀 팀원을 불러요.' },
  { kind: 'check', label: '검사 실패', hint: '세션 끝 아키텍처·N+1 검사가 실패한 채로 세션이 끝나면 그 팀원을 불러요.' },
  { kind: 'mention', label: '@부름', hint: '카드 댓글에서 @이름으로 부르면 그 팀원을 불러요. 댓글 앞부분과 카드 링크를 붙여요.' },
];

/** 실시간 알림(디스코드) 종류별 켜기/끄기와 시험 보내기. 팀 키로 접속했을 때만 보인다. */
export function AlertSettingsCard({ teamId, teamKey }: { teamId: string; teamKey: string }) {
  const [setting, setSetting] = useState<AlertSetting | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    api
      .getAlerts(teamId, teamKey)
      .then(setSetting)
      .catch((err) => setError(err instanceof ApiError ? err.message : '알림 설정을 불러오지 못했습니다.'));
  }, [teamId, teamKey]);

  async function toggle(kind: AlertKind, on: boolean) {
    setError(null);
    setNotice(null);
    setBusy(true);
    try {
      setSetting(await api.saveAlerts(teamId, { [kind]: on }, teamKey));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '저장에 실패했습니다.');
    } finally {
      setBusy(false);
    }
  }

  async function handleTest() {
    setError(null);
    setNotice(null);
    setBusy(true);
    try {
      await api.testAlerts(teamId, teamKey);
      setNotice('디스코드로 시험 알림을 보냈습니다.');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '보내기에 실패했습니다.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">실시간 알림 (디스코드)</h2>
        </CardTitle>
        <CardDescription>
          매일 진행 요약과 같은 웹훅을 써요(원문·코드는 안 보냄) · <HelpLink doc="discord">도움말</HelpLink>
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        {setting && !setting.webhookConfigured && (
          // 오류가 아니라 처음 설정 순서 안내라 빨간 경고 대신 빈 화면 안내로 둔다.
          <EmptyState>아래 매일 진행 요약에서 먼저 디스코드 웹훅 주소를 저장해 주세요.</EmptyState>
        )}
        <fieldset className="flex flex-col gap-3" disabled={busy || !setting}>
          <legend className="sr-only">알림 종류</legend>
          {KINDS.map(({ kind, label, hint }) => (
            <label key={kind} className="flex items-start gap-2 text-sm">
              <input
                type="checkbox"
                className="mt-1"
                checked={setting ? (setting[kind] ?? true) : true}
                onChange={(e) => toggle(kind, e.target.checked)}
              />
              <span>
                <strong className="font-medium">{label}</strong>
                <span className="block text-muted-foreground">{hint}</span>
              </span>
            </label>
          ))}
        </fieldset>
        {error && <ErrorAlert>{error}</ErrorAlert>}
        {notice && <SuccessAlert>{notice}</SuccessAlert>}
        <div>
          <Button type="button" variant="outline" disabled={busy || !setting?.webhookConfigured} onClick={handleTest}>
            알림 시험 보내기
          </Button>
        </div>
      </CardContent>
    </Card>
  );
}

/** 기록 키로 접속한 팀원이 자기 디스코드 아이디를 넣고 지운다. 아이디가 있어야 알림에서 @로 불린다. */
export function MyDiscordIdCard({ member, memberKey, onSaved }: { member: MemberInfo; memberKey: string; onSaved: () => Promise<void> }) {
  const [value, setValue] = useState(member.discordUserId ?? '');
  const [saved, setSaved] = useState<string | null>(member.discordUserId ?? null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function save(next: string | null) {
    setError(null);
    setNotice(null);
    setBusy(true);
    try {
      const result = await api.saveMyDiscordId(next, memberKey);
      setSaved(result.discordUserId ?? null);
      setValue(result.discordUserId ?? '');
      setNotice(result.discordUserId ? '저장했습니다. 이제 알림에서 @로 불려요.' : '지웠습니다. 알림에는 이름만 나와요.');
      await onSaved();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '저장에 실패했습니다.');
    } finally {
      setBusy(false);
    }
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    void save(value.trim() || null);
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">내 디스코드 아이디</h2>
        </CardTitle>
        <CardDescription>
          내 작업과 겹치면 디스코드에서 @로 불러요 · <HelpLink doc="discord">아이디 찾는 법</HelpLink>
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form className="flex flex-col gap-3" onSubmit={handleSubmit}>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="my-discord-id">내 디스코드 아이디(숫자)</Label>
            <Input
              id="my-discord-id"
              inputMode="numeric"
              autoComplete="off"
              maxLength={20}
              placeholder="예: 123456789012345678"
              value={value}
              onChange={(e) => setValue(e.target.value)}
            />
          </div>
          {error && <ErrorAlert>{error}</ErrorAlert>}
          {notice && <SuccessAlert>{notice}</SuccessAlert>}
          <div className="flex gap-2">
            <Button type="submit" disabled={busy}>
              저장
            </Button>
            <Button type="button" variant="ghost" disabled={busy || !saved} onClick={() => save(null)}>
              지우기
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
