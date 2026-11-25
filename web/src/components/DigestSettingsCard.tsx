import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { DigestSetting } from '../types';
import { ErrorAlert, Mono, SuccessAlert } from './common';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

const HOURS = Array.from({ length: 24 }, (_, h) => h);

/** 매일 진행 요약(디스코드 웹훅) 설정. 팀 키로 접속했을 때만 보인다. */
export function DigestSettingsCard({ teamId, teamKey }: { teamId: string; teamKey: string }) {
  const [setting, setSetting] = useState<DigestSetting | null>(null);
  const [webhookUrl, setWebhookUrl] = useState('');
  const [sendHour, setSendHour] = useState(9);
  const [enabled, setEnabled] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    api
      .getDigest(teamId, teamKey)
      .then((s) => {
        setSetting(s);
        setSendHour(s.sendHour);
        setEnabled(s.configured ? s.enabled : true);
      })
      .catch((err) => setError(err instanceof ApiError ? err.message : '설정을 불러오지 못했습니다.'));
  }, [teamId, teamKey]);

  async function handleSave(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    if (!setting?.configured && !webhookUrl.trim()) {
      setError('디스코드 웹훅 주소를 넣어 주세요.');
      return;
    }
    setBusy(true);
    try {
      const saved = await api.saveDigest(
        teamId,
        { webhookUrl: webhookUrl.trim() || undefined, sendHour, enabled },
        teamKey,
      );
      setSetting(saved);
      setWebhookUrl('');
      setNotice('저장했습니다.');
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
      const result = await api.testDigest(teamId, teamKey);
      setNotice(`디스코드로 메시지 ${result.messages}개를 보냈습니다.`);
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
          <h2 className="text-lg font-semibold">매일 진행 요약 (디스코드)</h2>
        </CardTitle>
        <CardDescription>
          매일 정한 시각(한국 시간)에 지난 24시간의 팀원별 세션 요약, 카드 이동, 겹침을 팀 디스코드 채널로 보냅니다.
          기록이 없는 날은 보내지 않습니다.
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form className="flex flex-col gap-4" onSubmit={handleSave}>
          <div className="flex flex-col gap-2">
            <Label htmlFor="digest-webhook">디스코드 웹훅 주소</Label>
            <Input
              id="digest-webhook"
              type="password"
              autoComplete="off"
              placeholder={setting?.configured ? `저장됨 (${setting.webhookHint}) — 바꿀 때만 입력` : 'https://discord.com/api/webhooks/...'}
              value={webhookUrl}
              onChange={(e) => setWebhookUrl(e.target.value)}
            />
            {setting?.configured && (
              <p className="text-sm text-muted-foreground">
                저장된 주소: <Mono>{setting.webhookHint}</Mono>
              </p>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-4">
            <div className="flex items-center gap-2">
              <Label htmlFor="digest-hour">보내는 시각</Label>
              <select
                id="digest-hour"
                className="h-9 rounded-md border border-input bg-background px-2 text-sm"
                value={sendHour}
                onChange={(e) => setSendHour(Number(e.target.value))}
              >
                {HOURS.map((h) => (
                  <option key={h} value={h}>
                    {String(h).padStart(2, '0')}:00
                  </option>
                ))}
              </select>
            </div>
            <label className="flex items-center gap-2 text-sm">
              <input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />
              매일 보내기 켜기
            </label>
          </div>
          {error && <ErrorAlert>{error}</ErrorAlert>}
          {notice && <SuccessAlert>{notice}</SuccessAlert>}
          <div className="flex gap-2">
            <Button type="submit" disabled={busy}>
              저장
            </Button>
            <Button type="button" variant="outline" disabled={busy || !setting?.configured} onClick={handleTest}>
              지금 보내 보기
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
