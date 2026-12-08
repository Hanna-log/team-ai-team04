import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { AgentModelCatalog, AgentModels, ModelOption } from '../types';
import { ErrorAlert, Mono, SuccessAlert } from './common';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Label } from '@/components/ui/label';

type Form = Record<keyof AgentModels, string>;

const DEFAULT_LABEL = '내 기본값 따름';
const EMPTY: Form = { claudeCode: '', claudeCodeEffort: '', codex: '', codexEffort: '', antigravity: '' };
// 팀·키 관리 화면의 다른 드롭다운과 같은 모양(기존 native select 규칙).
const selectStyle =
  'h-8 w-full rounded-lg border border-input bg-transparent px-2.5 text-base focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none disabled:opacity-50 dark:bg-input/30 md:text-sm';

function toForm(m: Partial<AgentModels>): Form {
  return {
    claudeCode: m.claudeCode ?? '',
    claudeCodeEffort: m.claudeCodeEffort ?? '',
    codex: m.codex ?? '',
    codexEffort: m.codexEffort ?? '',
    antigravity: m.antigravity ?? '',
  };
}

function toBody(f: Form): AgentModels {
  return {
    claudeCode: f.claudeCode || null,
    claudeCodeEffort: f.claudeCodeEffort || null,
    codex: f.codex || null,
    codexEffort: f.codexEffort || null,
    antigravity: f.antigravity || null,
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
  disabled,
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  options: ModelOption[];
  disabled: boolean;
  onChange: (v: string) => void;
}) {
  return (
    <div className="flex min-w-0 flex-1 flex-col gap-1.5">
      <Label htmlFor={id}>{label}</Label>
      <select id={id} className={selectStyle} value={value} disabled={disabled} onChange={(e) => onChange(e.target.value)}>
        <option value="">{DEFAULT_LABEL}</option>
        {options.map((o) => (
          <option key={o.value} value={o.value}>
            {o.label}
          </option>
        ))}
      </select>
    </div>
  );
}

function AgentRow({
  title,
  scope,
  mine,
  where,
  children,
}: {
  title: string;
  scope: string;
  mine: boolean;
  where: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="mb-1 flex flex-wrap items-center gap-2 text-sm font-semibold">
        {title}
        <Badge variant={scope === '요약만' ? 'outline' : 'secondary'}>{scope}</Badge>
        {mine && <Badge variant="outline">내 에이전트</Badge>}
      </legend>
      <div className="flex flex-col gap-3 sm:flex-row">{children}</div>
      <p className="text-sm text-muted-foreground">{where}</p>
    </fieldset>
  );
}

/**
 * 기록 키로 접속한 팀원이 AI별 모델·노력치를 드롭다운으로 고른다. 맨 위 '내 기본값 따름'이면 team-ai가 아무것도 쓰지 않는다.
 * 고른 값은 team-ai를 쓰는 이 프로젝트 설정에만 들어가고, 내 컴퓨터 전체 기본값은 바뀌지 않는다. 목록은 서버 고정 목록이다.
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
        if (alive) setError(err instanceof ApiError ? err.message : '내 모델 설정을 불러오지 못했습니다.');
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
      setNotice('저장했습니다. 다음 AI 세션을 시작할 때 이 프로젝트에 반영돼요.');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '저장에 실패했습니다.');
    } finally {
      setBusy(false);
    }
  }

  function set<K extends keyof Form>(key: K, value: string) {
    const next = { ...form, [key]: value };
    // Codex는 모델마다 받는 노력치가 달라, 새 모델이 받지 않는 노력치는 비운다.
    if (key === 'codex' && catalog && next.codexEffort) {
      const model = catalog.codexModels.find((m) => m.value === value);
      if (model && !model.efforts.includes(next.codexEffort)) next.codexEffort = '';
    }
    setForm(next);
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    void save(form);
  }

  const loading = catalog === null;
  const codexModel = catalog?.codexModels.find((m) => m.value === form.codex);
  const codexEfforts = catalog
    ? catalog.codexEfforts.filter((e) => !codexModel || codexModel.efforts.includes(e.value))
    : [];
  const filled = (v: string) => v !== '';
  const hint = (file: string, keys: string, used: boolean) =>
    used ? (
      <>
        <Mono>{file}</Mono>의 {keys}에 넣고 요약에도 써요
      </>
    ) : (
      '모두 내 기본값 · 아무것도 쓰지 않아요'
    );

  return (
    <Card role="region" aria-label="AI별 작업 모델">
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">AI별 작업 모델</h2>
        </CardTitle>
        <CardDescription>
          이 프로젝트에서만 쓸 모델과 노력치예요 · 내 기본값을 따르면 내 컴퓨터 전체 설정은 바뀌지 않아요
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form className="flex flex-col gap-5" onSubmit={handleSubmit}>
          <AgentRow
            title="Claude Code"
            scope="작업 + 요약"
            mine={myAgent === 'claude-code'}
            where={hint('.claude/settings.local.json', 'model·effortLevel', filled(form.claudeCode) || filled(form.claudeCodeEffort))}
          >
            <Picker id="my-model-claude" label="Claude Code 모델" value={form.claudeCode} options={catalog?.claudeCodeModels ?? []}
              disabled={loading || busy} onChange={(v) => set('claudeCode', v)} />
            <Picker id="my-effort-claude" label="Claude Code 노력치" value={form.claudeCodeEffort}
              options={catalog?.claudeCodeEfforts ?? []} disabled={loading || busy} onChange={(v) => set('claudeCodeEffort', v)} />
          </AgentRow>
          <AgentRow
            title="Codex"
            scope="작업 + 요약"
            mine={myAgent === 'codex'}
            where={
              filled(form.codex) || filled(form.codexEffort) ? (
                <>
                  <Mono>.codex/config.toml</Mono>의 model·model_reasoning_effort에 넣고 요약에도 써요(Codex가 신뢰한 프로젝트에서만 적용)
                </>
              ) : (
                '모두 내 기본값 · 아무것도 쓰지 않아요'
              )
            }
          >
            <Picker id="my-model-codex" label="Codex 모델" value={form.codex} options={catalog?.codexModels ?? []}
              disabled={loading || busy} onChange={(v) => set('codex', v)} />
            <Picker id="my-effort-codex" label="Codex 노력치" value={form.codexEffort} options={codexEfforts}
              disabled={loading || busy} onChange={(v) => set('codexEffort', v)} />
          </AgentRow>
          <AgentRow
            title="Antigravity"
            scope="요약만"
            mine={myAgent === 'antigravity'}
            where="프로젝트 단위 작업 모델 설정이 없어 요약에만 써요 · 노력치는 모델 이름에 들어 있어요"
          >
            <Picker id="my-model-agy" label="Antigravity 모델(노력치 포함)" value={form.antigravity}
              options={catalog?.antigravityModels ?? []} disabled={loading || busy} onChange={(v) => set('antigravity', v)} />
          </AgentRow>
          {error && <ErrorAlert>{error}</ErrorAlert>}
          {notice && <SuccessAlert>{notice}</SuccessAlert>}
          <div className="flex gap-2">
            <Button type="submit" disabled={busy || loading}>
              저장
            </Button>
            <Button type="button" variant="ghost" disabled={busy || loading || Object.values(form).every((v) => !v)}
              onClick={() => save(EMPTY)}>
              모두 내 기본값으로
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
