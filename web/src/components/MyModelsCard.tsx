import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { AgentModels } from '../types';
import { ErrorAlert, Mono, SuccessAlert } from './common';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

type Field = keyof AgentModels;

const AGENTS: readonly {
  field: Field;
  agent: string;
  label: string;
  scope: string;
  file?: string;
  note: string;
  placeholder: string;
  suggestions: readonly string[];
}[] = [
  {
    field: 'claudeCode',
    agent: 'claude-code',
    label: 'Claude Code',
    scope: '작업 + 요약',
    file: '.claude/settings.local.json',
    note: '의 model에 넣고 요약에도 써요',
    placeholder: '예: sonnet, opus, haiku, claude-sonnet-5-5',
    suggestions: ['sonnet', 'opus', 'haiku', 'opusplan', 'sonnet[1m]', 'opus[1m]'],
  },
  {
    field: 'codex',
    agent: 'codex',
    label: 'Codex',
    scope: '작업 + 요약',
    file: '.codex/config.toml',
    note: '의 model에 넣고 요약에도 써요(Codex가 신뢰한 프로젝트에서만 적용)',
    placeholder: 'codex 안 /model에 보이는 모델 이름',
    suggestions: [],
  },
  {
    field: 'antigravity',
    agent: 'antigravity',
    label: 'Antigravity',
    scope: '요약만',
    note: 'Antigravity에는 프로젝트 단위 작업 모델 설정이 없어 요약에만 써요',
    placeholder: 'agy models에 나오는 이름',
    suggestions: [],
  },
];

const EMPTY: AgentModels = { claudeCode: null, codex: null, antigravity: null };
const MAX = 100;

function toForm(m: AgentModels): Record<Field, string> {
  return { claudeCode: m.claudeCode ?? '', codex: m.codex ?? '', antigravity: m.antigravity ?? '' };
}

/**
 * 기록 키로 접속한 팀원이 AI별 작업 모델을 고른다. 비워 두면 내 기본값을 따른다(team-ai가 아무것도 쓰지 않음).
 * 고른 값은 team-ai를 쓰는 이 프로젝트 설정에만 들어가고, 내 컴퓨터 전체 기본값은 바뀌지 않는다.
 */
export function MyModelsCard({ memberKey, myAgent }: { memberKey: string; myAgent?: string }) {
  const [form, setForm] = useState<Record<Field, string>>(toForm(EMPTY));
  const [loaded, setLoaded] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    api
      .getMyModels(memberKey)
      .then((m) => {
        if (!alive) return;
        setForm(toForm(m));
        setLoaded(true);
      })
      .catch((err) => {
        if (!alive) return;
        setError(err instanceof ApiError ? err.message : '내 모델 설정을 불러오지 못했습니다.');
      });
    return () => {
      alive = false;
    };
  }, [memberKey]);

  async function save(next: Record<Field, string>) {
    setError(null);
    setNotice(null);
    setBusy(true);
    try {
      const body: AgentModels = {
        claudeCode: next.claudeCode.trim() || null,
        codex: next.codex.trim() || null,
        antigravity: next.antigravity.trim() || null,
      };
      const result = await api.saveMyModels(body, memberKey);
      setForm(toForm(result));
      setLoaded(true);
      setNotice('저장했습니다. 다음 AI 세션을 시작할 때 이 프로젝트에 반영돼요.');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '저장에 실패했습니다.');
    } finally {
      setBusy(false);
    }
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    void save(form);
  }

  return (
    <Card role="region" aria-label="AI별 작업 모델">
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">AI별 작업 모델</h2>
        </CardTitle>
        <CardDescription>
          이 프로젝트에서만 쓸 모델이에요 · 비워 두면 내 기본값을 따르고 내 컴퓨터 전체 설정은 바뀌지 않아요
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form className="flex flex-col gap-4" onSubmit={handleSubmit}>
          {AGENTS.map((a) => {
            const id = `my-model-${a.field}`;
            const listId = a.suggestions.length > 0 ? `${id}-list` : undefined;
            return (
              <div key={a.field} className="flex flex-col gap-1.5">
                <div className="flex flex-wrap items-center gap-2">
                  <Label htmlFor={id}>{a.label} 모델</Label>
                  <Badge variant={a.scope === '요약만' ? 'outline' : 'secondary'}>{a.scope}</Badge>
                  {myAgent === a.agent && <Badge variant="outline">내 에이전트</Badge>}
                </div>
                <Input
                  id={id}
                  autoComplete="off"
                  spellCheck={false}
                  maxLength={MAX}
                  list={listId}
                  placeholder={a.placeholder}
                  value={form[a.field]}
                  disabled={!loaded && !error}
                  aria-describedby={`${id}-hint`}
                  onChange={(e) => setForm({ ...form, [a.field]: e.target.value })}
                />
                {listId && (
                  <datalist id={listId}>
                    {a.suggestions.map((s) => (
                      <option key={s} value={s} />
                    ))}
                  </datalist>
                )}
                <p id={`${id}-hint`} className="text-sm text-muted-foreground">
                  {form[a.field].trim() ? (
                    <>
                      {a.file && <Mono>{a.file}</Mono>}
                      {a.note}
                    </>
                  ) : (
                    '비어 있음 · 내 기본값을 따라요(아무것도 쓰지 않음)'
                  )}
                </p>
              </div>
            );
          })}
          {error && <ErrorAlert>{error}</ErrorAlert>}
          {notice && <SuccessAlert>{notice}</SuccessAlert>}
          <div className="flex gap-2">
            <Button type="submit" disabled={busy || (!loaded && !error)}>
              저장
            </Button>
            <Button
              type="button"
              variant="ghost"
              disabled={busy || (!form.claudeCode && !form.codex && !form.antigravity)}
              onClick={() => save(toForm(EMPTY))}
            >
              모두 비우기
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
