import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { ActivityUnit, AgentModelCatalog, AgentModels, ModelOption, SummaryFrequency } from '../types';
import { ErrorAlert, Mono, SuccessAlert } from './common';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { AppSelect } from '@/components/ui/app-select';

type Form = Record<Exclude<keyof AgentModels, 'summaryFrequency' | 'activityUnit'>, string> & {
  summaryFrequency: SummaryFrequency;
  activityUnit: ActivityUnit;
};

const EMPTY: Form = {
  claudeCode: '', claudeCodeEffort: '', codex: '', codexEffort: '', antigravity: '', summaryFrequency: 'every', activityUnit: 'minute',
  githubLogin: '',
};

/** 요약 횟수 고르기. every가 원래 방식(기본값)이다. */
const FREQUENCY_OPTIONS: { value: SummaryFrequency; label: string }[] = [
  { value: 'every', label: '답변이 끝날 때마다·세션 끝 (기본)' },
  { value: 'reduced', label: '줄이기: 30분마다·브랜치 바꿀 때·세션 끝 (Antigravity는 10분마다)' },
  { value: 'minimal', label: '최소: 1시간마다·브랜치 바꿀 때·세션 끝 (Antigravity는 30분마다)' },
];

function toFrequency(v: unknown): SummaryFrequency {
  return v === 'reduced' || v === 'minimal' ? v : 'every';
}

/** 활동 시각 공개 단위 고르기. 분 단위가 원래 방식(기본값)이다. */
const UNIT_OPTIONS: { value: ActivityUnit; label: string }[] = [
  { value: 'minute', label: '분 단위 (기본)' },
  { value: '30m', label: '30분 단위' },
  { value: '1h', label: '1시간 단위' },
  { value: '2h', label: '2시간 단위' },
  { value: '3h', label: '3시간 단위' },
];

function toUnit(v: unknown): ActivityUnit {
  return v === '30m' || v === '1h' || v === '2h' || v === '3h' ? v : 'minute';
}

/** 비운 칸이면 쓰는 가벼운 기본 요약 모델(키트 lib.py SUMMARY_DEFAULTS와 같은 값). */
const SUMMARY_DEFAULT_LABELS = {
  claudeCode: '기본: haiku',
  codex: '기본: GPT-6-Luna',
  antigravity: '기본: Gemini 4 Hydrogen (Low)',
} as const;

function toForm(m: Partial<AgentModels>): Form {
  return {
    claudeCode: m.claudeCode ?? '',
    claudeCodeEffort: m.claudeCodeEffort ?? '',
    codex: m.codex ?? '',
    codexEffort: m.codexEffort ?? '',
    antigravity: m.antigravity ?? '',
    summaryFrequency: toFrequency(m.summaryFrequency),
    activityUnit: toUnit(m.activityUnit),
    githubLogin: m.githubLogin ?? '',
  };
}

function toBody(f: Form): AgentModels {
  return {
    claudeCode: f.claudeCode || null,
    claudeCodeEffort: f.claudeCodeEffort || null,
    codex: f.codex || null,
    codexEffort: f.codexEffort || null,
    antigravity: f.antigravity || null,
    summaryFrequency: f.summaryFrequency,
    activityUnit: f.activityUnit,
    githubLogin: f.githubLogin.trim() || null,
  };
}

/** 서버 응답이 비었거나 모양이 달라도 화면이 깨지지 않게 배열만 남긴다. */
function normalizeCatalog(raw: Partial<AgentModelCatalog> | null | undefined): AgentModelCatalog {
  const list = <T,>(v: T[] | undefined): T[] => (Array.isArray(v) ? v : []);
  return {
    claudeCodeModels: list(raw?.claudeCodeModels),
    claudeCodeEfforts: list(raw?.claudeCodeEfforts),
    codexModels: list(raw?.codexModels).map((m) => ({ ...m, efforts: Array.isArray(m.efforts) ? m.efforts : [] })),
    codexEfforts: list(raw?.codexEfforts),
    antigravityModels: list(raw?.antigravityModels),
  };
}

function Picker({
  id,
  label,
  value,
  options,
  defaultLabel,
  disabled,
  mine,
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  options: ModelOption[];
  defaultLabel: string;
  disabled: boolean;
  mine: boolean;
  onChange: (v: string) => void;
}) {
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id} className="flex items-center gap-2">
        {label}
        {mine && <Badge variant="outline">내 에이전트</Badge>}
      </Label>
      <AppSelect id={id} value={value} disabled={disabled} onValueChange={onChange}
        options={[{ value: '', label: defaultLabel }, ...options.map(({ value: v, label: l }) => ({ value: v, label: l }))]} />
    </div>
  );
}

/**
 * 개인 키로 접속한 팀원이 AI별 요약 모델을 고른다. 비운 칸은 가벼운 기본 모델로 요약한다.
 * 작업 모델은 건드리지 않는다(각자 기본값·/model로 고른 값). 대화 중 /teamai-summary-model로 바꿔도 여기에 반영되고,
 * 웹과 명령 중 마지막에 바꾼 값을 쓴다. 노력치 칸은 요약에 쓰지 않아 보이지 않고, 저장할 때 원래 값을 그대로 보낸다.
 */
export function MyModelsCard({ memberKey, myAgent }: { memberKey: string; myAgent?: string }) {
  const [form, setForm] = useState<Form>(EMPTY);
  const [catalog, setCatalog] = useState<AgentModelCatalog | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    Promise.all([api.getModelOptions(memberKey), api.getMyModels(memberKey)])
      .then(([options, mine]) => {
        if (!alive) return;
        setCatalog(normalizeCatalog(options));
        setForm(toForm(mine ?? {}));
      })
      .catch((err) => {
        if (alive) setError(err instanceof ApiError ? err.message : '요약 모델 설정을 불러오지 못했습니다.');
      });
    return () => {
      alive = false;
    };
  }, [memberKey]);

  async function save(next: Form) {
    setError(null);
    setNotice(null);
    setBusy(true);
    try {
      const result = await api.saveMyModels(toBody(next), memberKey);
      setForm(toForm(result));
      setNotice('저장했습니다. 다음 기록 때 내 컴퓨터로 받아 와 그다음 요약부터 써요.');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '저장에 실패했습니다.');
    } finally {
      setBusy(false);
    }
  }

  function set(key: 'claudeCode' | 'codex' | 'antigravity', value: string) {
    setForm((prev) => ({ ...prev, [key]: value }));
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    // 노력치 칸은 화면에 없다. 서버가 모델·노력치 짝을 검사하므로, 새 Codex 모델이 받지 않는 옛 노력치는 비운다.
    const next = { ...form };
    const codexModel = catalog?.codexModels.find((m) => m.value === next.codex);
    if (codexModel && next.codexEffort && !codexModel.efforts.includes(next.codexEffort)) next.codexEffort = '';
    void save(next);
  }

  const loading = catalog === null;
  const untouched = !form.claudeCode && !form.codex && !form.antigravity;

  return (
    <Card role="region" aria-label="AI별 요약 모델">
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">AI별 요약 모델</h2>
        </CardTitle>
        <CardDescription>
          세션 요약을 쓸 모델이에요 · 작업 모델은 그대로(내 기본값이나 /model로 고른 값) · 비우면 가벼운 기본 모델로 요약해요
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form className="flex flex-col gap-4" onSubmit={handleSubmit}>
          <div className="grid gap-3 sm:grid-cols-3">
            <Picker id="my-summary-claude" label="Claude Code" value={form.claudeCode} options={catalog?.claudeCodeModels ?? []}
              defaultLabel={SUMMARY_DEFAULT_LABELS.claudeCode} mine={myAgent === 'claude-code'} disabled={loading || busy}
              onChange={(v) => set('claudeCode', v)} />
            <Picker id="my-summary-codex" label="Codex" value={form.codex} options={catalog?.codexModels ?? []}
              defaultLabel={SUMMARY_DEFAULT_LABELS.codex} mine={myAgent === 'codex'} disabled={loading || busy}
              onChange={(v) => set('codex', v)} />
            <Picker id="my-summary-agy" label="Antigravity" value={form.antigravity} options={catalog?.antigravityModels ?? []}
              defaultLabel={SUMMARY_DEFAULT_LABELS.antigravity} mine={myAgent === 'antigravity'} disabled={loading || busy}
              onChange={(v) => set('antigravity', v)} />
          </div>
          <div className="flex min-w-0 flex-col gap-1.5">
            <Label htmlFor="my-summary-frequency">요약 횟수</Label>
            <AppSelect id="my-summary-frequency" value={form.summaryFrequency} disabled={loading || busy}
              onValueChange={(v) => setForm((prev) => ({ ...prev, summaryFrequency: toFrequency(v) }))}
              options={FREQUENCY_OPTIONS} />
            <p className="text-xs text-muted-foreground">
              요약은 내 AI 구독으로 돌아요. 답변마다 요약하면 기록이 바로바로 쌓이고, 줄일수록 사용량이 줄어요(더 줄이려면
              환경 변수 <Mono>TEAMAI_SUMMARY_INTERVAL</Mono>에 초 단위 간격을 직접 넣어요). 세션 끝 신호 없이 닫힌 세션의 남은 부분은 다음 세션을 시작할 때 채워요.
              대화 중에는 <Mono>/teamai-summary-frequency minimal</Mono>로도 바꿀 수 있어요(Codex·Antigravity는{' '}
              <Mono>bash .teamai/hooks/summary-frequency.sh minimal</Mono>).
            </p>
          </div>
          <div className="flex min-w-0 flex-col gap-1.5">
            <Label htmlFor="my-activity-unit">다른 팀원에게 보이는 내 활동 시각</Label>
            <AppSelect id="my-activity-unit" value={form.activityUnit} disabled={loading || busy}
              onValueChange={(v) => setForm((prev) => ({ ...prev, activityUnit: toUnit(v) }))}
              options={UNIT_OPTIONS} />
            <p className="text-xs text-muted-foreground">
              고르면 다른 팀원과 팀 키에는 내 세션의 시작·끝·바뀐 파일·테스트 시각과 검색 결과 시각이 그 단위로 묶여 보여요(예: 15:07 → 15:00).
              내 화면은 항상 분 단위예요. 이벤트 타임라인은 단위와 상관없이 본인만 보고, 겹침 경고는 그대로 와요.
            </p>
          </div>
          <div className="flex min-w-0 flex-col gap-1.5">
            <Label htmlFor="my-github-login">내 GitHub 아이디</Label>
            <Input id="my-github-login" value={form.githubLogin} disabled={loading || busy} maxLength={39}
              placeholder="예: Hanna-log" autoComplete="off"
              onChange={(e) => setForm((prev) => ({ ...prev, githubLogin: e.target.value }))} />
            <p className="text-xs text-muted-foreground">
              계획판의 <strong>내 담당 이슈 모두 가져오기</strong>가 이 아이디가 담당자인 열린 이슈를 카드로 가져와요.
            </p>
          </div>
          <p className="text-sm text-muted-foreground">
            대화 중에는 <Mono>/teamai-summary-model 모델</Mono>로도 바꿀 수 있어요(Codex·Antigravity는{' '}
            <Mono>bash .teamai/hooks/summary-model.sh codex 모델</Mono>). 웹과 명령 중 마지막에 바꾼 값을 써요.
          </p>
          {error && <ErrorAlert>{error}</ErrorAlert>}
          {notice && <SuccessAlert>{notice}</SuccessAlert>}
          <div className="flex gap-2">
            <Button type="submit" disabled={busy || loading}>
              저장
            </Button>
            <Button type="button" variant="ghost" disabled={busy || loading || untouched}
              onClick={() => save({ ...form, claudeCode: '', codex: '', antigravity: '' })}>
              모두 기본 모델로
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
