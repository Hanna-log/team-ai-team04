import { useEffect, useId, useState, type FormEvent } from 'react';
import { Download, RotateCcw, Trash2 } from 'lucide-react';
import { api, ApiError } from '../api';
import { formatDateTime } from '../format';
import { josa } from '../lib/josa';
import type { DataPolicy, TeamInfo } from '../types';
import { ErrorAlert, HelpLink, SuccessAlert } from './common';
import { AppSelect } from '@/components/ui/app-select';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

/** 원문 보존 기간 고르기: 빈 값은 무기한. */
const RETENTION_OPTIONS: readonly { value: string; label: string }[] = [
  { value: '', label: '무기한(기본)' },
  { value: '30', label: '30일' },
  { value: '90', label: '90일' },
  { value: '180', label: '180일' },
];

interface TeamDataCardProps {
  team: TeamInfo;
  accessKey: string;
}

/**
 * 데이터 보관과 삭제(팀 키 전용, ops/01): 팀 데이터 내려받기(zip), 원문 보존 기간, 기록 초기화, 팀 삭제 예정.
 * 삭제 예정이면 모든 키가 바로 막히므로, 되살리기는 로그인 화면에서 팀 키로 한다.
 */
export function TeamDataCard({ team, accessKey }: TeamDataCardProps) {
  const [policy, setPolicy] = useState<DataPolicy | null>(null);
  const [retention, setRetention] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [exporting, setExporting] = useState(false);
  const [saving, setSaving] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [confirmName, setConfirmName] = useState('');
  const [deleting, setDeleting] = useState(false);
  const [resetOpen, setResetOpen] = useState(false);
  const [resetName, setResetName] = useState('');
  const [resetting, setResetting] = useState(false);
  const resetId = useId();
  const retentionId = useId();
  const confirmId = useId();

  useEffect(() => {
    let cancelled = false;
    api
      .getDataPolicy(team.id, accessKey)
      .then((p) => {
        if (cancelled) return;
        setPolicy(p);
        setRetention(p.promptRetentionDays ? String(p.promptRetentionDays) : '');
      })
      .catch(() => {
        if (!cancelled) setPolicy(null);
      });
    return () => {
      cancelled = true;
    };
  }, [team.id, accessKey]);

  async function handleExport() {
    setError(null);
    setNotice(null);
    setExporting(true);
    try {
      await api.exportTeam(team.id);
      setNotice('팀 데이터 zip을 내려받았어요. 공유하지 않은 원문과 키 해시는 들어 있지 않아요.');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀 데이터를 내려받지 못했어요.');
    } finally {
      setExporting(false);
    }
  }

  async function handleSaveRetention() {
    setError(null);
    setNotice(null);
    setSaving(true);
    try {
      const saved = await api.savePromptRetention(team.id, retention ? Number(retention) : null, accessKey);
      setPolicy(saved);
      setNotice(
        saved.promptRetentionDays
          ? `원문을 ${saved.promptRetentionDays}일 동안 보관해요. 지난 원문은 하루 한 번 지워요.`
          : '원문을 기한 없이 보관해요.',
      );
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '원문 보존 기간을 바꾸지 못했어요.');
    } finally {
      setSaving(false);
    }
  }

  async function handleDelete(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    setDeleting(true);
    try {
      const scheduled = await api.scheduleTeamDeletion(team.id, confirmName.trim(), accessKey);
      setPolicy(scheduled);
      setConfirming(false);
      setConfirmName('');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀을 삭제 예정으로 두지 못했어요.');
    } finally {
      setDeleting(false);
    }
  }

  async function handleReset(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    setResetting(true);
    try {
      await api.resetTeamRecords(team.id, resetName.trim(), accessKey);
      setResetOpen(false);
      setResetName('');
      setNotice('기록을 모두 지웠어요. 팀원과 키, 설정은 그대로예요.');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '기록을 초기화하지 못했어요.');
    } finally {
      setResetting(false);
    }
  }

  const savedRetention = policy?.promptRetentionDays ? String(policy.promptRetentionDays) : '';
  const scheduled = policy?.deletionScheduledAt != null;

  return (
    <Card role="region" aria-label="데이터 보관과 삭제">
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">데이터 보관과 삭제</h2>
        </CardTitle>
        <CardDescription>
          팀 키로만 바꿀 수 있어요 · <HelpLink doc="data-retention">도움말</HelpLink>
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        {error && <ErrorAlert>{error}</ErrorAlert>}
        {notice && <SuccessAlert>{notice}</SuccessAlert>}

        {scheduled ? (
          <div role="status" className="flex flex-col gap-2 rounded-md border border-signal-blocked/40 bg-signal-blocked-bg p-3">
            <p className="flex items-center gap-1.5 font-semibold text-signal-blocked">
              <Trash2 aria-hidden="true" className="size-4" />
              삭제 예정
            </p>
            <p className="text-sm text-foreground">
              {team.name} 팀의 모든 키가 막혔어요. <time className="font-mono">{formatDateTime(policy?.deleteAfter)}</time>{' '}
              뒤 실제로 지워져요. 그 전에 로그인 화면에서 팀 키를 넣으면 되살릴 수 있어요.
            </p>
            <Button type="button" variant="outline" size="sm" className="self-start" onClick={() => window.location.reload()}>
              로그인 화면으로
            </Button>
          </div>
        ) : (
          <>
            <section aria-label="팀 데이터 내려받기" className="flex flex-col gap-1.5">
              <h3 className="text-base font-semibold">팀 데이터 내려받기</h3>
              <p className="text-sm text-muted-foreground">
                세션 요약, 직접 작업, 카드·대화, 리뷰, 규칙 이력, 팀원 목록을 JSON 파일 묶음(zip)으로 받아요.
              </p>
              <Button type="button" variant="outline" className="self-start" disabled={exporting} onClick={handleExport}>
                <Download aria-hidden="true" />
                {exporting ? '만드는 중…' : '팀 데이터 내려받기(zip)'}
              </Button>
            </section>

            <section aria-label="원문 보존 기간" className="flex flex-col gap-1.5">
              <Label htmlFor={retentionId} className="text-base font-semibold">
                원문 보존 기간
              </Label>
              <p className="text-sm text-muted-foreground">팀원이 공유한 원문(프롬프트)을 얼마나 둘지 정해요. 지난 원문은 지워요.</p>
              <div className="flex flex-wrap items-center gap-2">
                <AppSelect
                  id={retentionId}
                  className="w-auto min-w-40"
                  value={retention}
                  onValueChange={setRetention}
                  options={RETENTION_OPTIONS.map((o) => ({ value: o.value, label: o.label }))}
                />
                <Button
                  type="button"
                  variant="outline"
                  disabled={saving || policy == null || retention === savedRetention}
                  onClick={handleSaveRetention}
                >
                  {saving ? '저장 중…' : '저장'}
                </Button>
              </div>
            </section>

            <section aria-label="기록 초기화" className="flex flex-col gap-1.5 border-t border-border pt-4">
              <h3 className="text-base font-semibold text-destructive">기록 초기화</h3>
              <p className="text-sm text-muted-foreground">
                카드·대화, 세션 요약, 직접 작업, 리뷰, 규칙 이력을 모두 지워요. 팀원과 키, 알림·요약 설정, 감사 기록은 그대로
                남아요. <strong>되돌릴 수 없으니</strong> 먼저 팀 데이터를 내려받아 두세요.
              </p>
              {resetOpen ? (
                <form onSubmit={handleReset} className="flex flex-col gap-2">
                  <Label htmlFor={resetId}>
                    <span>
                      확인을 위해 팀 이름 <strong>{team.name}</strong>
                      {josa(team.name, '을/를')} 그대로 입력해 주세요.
                    </span>
                  </Label>
                  <Input
                    id={resetId}
                    autoComplete="off"
                    maxLength={100}
                    value={resetName}
                    onChange={(e) => setResetName(e.target.value)}
                  />
                  <div className="flex flex-wrap gap-2">
                    <Button type="submit" variant="destructive" disabled={resetting || resetName.trim() !== team.name}>
                      {resetting ? '지우는 중…' : '기록 모두 지우기'}
                    </Button>
                    <Button
                      type="button"
                      variant="ghost"
                      onClick={() => {
                        setResetOpen(false);
                        setResetName('');
                      }}
                    >
                      취소
                    </Button>
                  </div>
                </form>
              ) : (
                <Button type="button" variant="outline" className="self-start text-destructive" onClick={() => setResetOpen(true)}>
                  <RotateCcw aria-hidden="true" />
                  기록 초기화…
                </Button>
              )}
            </section>

            <section aria-label="팀 삭제" className="flex flex-col gap-1.5 border-t border-border pt-4">
              <h3 className="text-base font-semibold text-destructive">팀 삭제</h3>
              <p className="text-sm text-muted-foreground">
                30일 동안 '삭제 예정'으로 두고 모든 키를 바로 막아요. 30일 안에는 팀 키로 되살릴 수 있고, 그 뒤에는 모든 기록이
                지워져요.
              </p>
              {confirming ? (
                <form onSubmit={handleDelete} className="flex flex-col gap-2">
                  <Label htmlFor={confirmId}>
                    <span>
                      확인을 위해 팀 이름 <strong>{team.name}</strong>
                      {josa(team.name, '을/를')} 그대로 입력해 주세요.
                    </span>
                  </Label>
                  <Input
                    id={confirmId}
                    autoComplete="off"
                    maxLength={100}
                    value={confirmName}
                    onChange={(e) => setConfirmName(e.target.value)}
                  />
                  <div className="flex flex-wrap gap-2">
                    <Button type="submit" variant="destructive" disabled={deleting || confirmName.trim() !== team.name}>
                      {deleting ? '삭제 예정으로 두는 중…' : '삭제 예정으로 두기'}
                    </Button>
                    <Button
                      type="button"
                      variant="ghost"
                      onClick={() => {
                        setConfirming(false);
                        setConfirmName('');
                      }}
                    >
                      취소
                    </Button>
                  </div>
                </form>
              ) : (
                <Button type="button" variant="outline" className="self-start text-destructive" onClick={() => setConfirming(true)}>
                  <Trash2 aria-hidden="true" />
                  팀 삭제…
                </Button>
              )}
            </section>
          </>
        )}
      </CardContent>
    </Card>
  );
}
