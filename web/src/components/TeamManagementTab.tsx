import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import { AGENT_CHOICES, agentLabel, formatShortTime } from '../format';
import type { AgentType, IssuedKey, MeResponse, MemberInfo } from '../types';
import { PrivacyNotice } from './PrivacyNotice';
import { DigestSettingsCard } from './DigestSettingsCard';
import { IntegrationKeyCard } from './IntegrationKeyCard';
import { ObservabilityCard } from './ObservabilityCard';
import { AlertSettingsCard, MyDiscordIdCard } from './AlertSettings';
import { MyModelsCard } from './MyModelsCard';
import { CommandLine, EmptyState, ErrorAlert, HelpLink, KitOutdatedBadge, LeftBadge, Mono, SecretBox } from './common';
import { TeamDataCard } from './TeamDataCard';
import { currentKeyFileSetupCommand, downloadKeyFile, keyFileName, keyFilePaths } from '../setupCommand';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';

interface TeamManagementTabProps {
  me: MeResponse;
  accessKey: string;
  members: MemberInfo[];
  onMembersChanged: () => Promise<void>;
  onSwitchKey: (newKey: string) => Promise<void>;
}

export function TeamManagementTab({
  me,
  accessKey,
  members,
  onMembersChanged,
  onSwitchKey,
}: TeamManagementTabProps) {
  const [name, setName] = useState('');
  const [agent, setAgent] = useState<AgentType>('claude-code');
  const [issued, setIssued] = useState<IssuedKey | null>(null);
  const [busyMemberId, setBusyMemberId] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [newTeamKey, setNewTeamKey] = useState<string | null>(null);
  const [reissuing, setReissuing] = useState(false);

  const [removing, setRemoving] = useState<MemberInfo | null>(null);

  const isTeamAdmin = me.kind === 'TEAM';
  const current = members.filter((m) => !m.removedAt);
  const left = members.filter((m) => m.removedAt);

  async function handleRemoveMember(member: MemberInfo) {
    setError(null);
    setBusyMemberId(member.id);
    try {
      await api.removeMember(me.team.id, member.id, accessKey);
      setRemoving(null);
      await onMembersChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀원 내보내기에 실패했습니다.');
    } finally {
      setBusyMemberId(null);
    }
  }

  async function handleChangeAgent(member: MemberInfo, next: AgentType) {
    if (next === member.agent) return;
    setError(null);
    setBusyMemberId(member.id);
    try {
      await api.changeMemberAgent(me.team.id, member.id, next, accessKey);
      await onMembersChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '에이전트 바꾸기에 실패했습니다.');
    } finally {
      setBusyMemberId(null);
    }
  }

  async function handleAddMember(e: FormEvent) {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) {
      setError('팀원 이름을 입력해 주세요.');
      return;
    }
    setError(null);
    setSubmitting(true);
    try {
      const added = await api.addMember(me.team.id, trimmed, agent, accessKey);
      setName('');
      await onMembersChanged();
      // 팀원 추가 직후 바로 기록 키를 발급해 한 화면에서 연결 안내까지 보여준다.
      const keyResult = await api.issueKey(me.team.id, added.id, accessKey);
      setIssued(keyResult);
      await onMembersChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀원 추가에 실패했습니다.');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleIssueKey(memberId: string) {
    // 재발급은 그 팀원의 지금 키와 로그인을 바로 끊는다(되돌릴 수 없음).
    const target = members.find((m) => m.id === memberId);
    if (target?.keyPrefix && !window.confirm(`${target.name}의 키를 다시 발급할까요? 지금 키와 로그인은 바로 끊깁니다.`)) {
      return;
    }
    setError(null);
    setBusyMemberId(memberId);
    try {
      const keyResult = await api.issueKey(me.team.id, memberId, accessKey);
      setIssued(keyResult);
      await onMembersChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '키 발급에 실패했습니다.');
    } finally {
      setBusyMemberId(null);
    }
  }

  async function handleReissueTeamKey() {
    if (!window.confirm('팀 키를 다시 발급할까요? 지금 팀 키는 바로 쓸 수 없게 됩니다.')) {
      return;
    }
    setError(null);
    setReissuing(true);
    try {
      const created = await api.reissueTeamKey(me.team.id, accessKey);
      setNewTeamKey(created.teamKey);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀 키 재발급에 실패했습니다.');
    } finally {
      setReissuing(false);
    }
  }

  async function copy(id: string, value: string) {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedId(id);
      setTimeout(() => setCopiedId((prev) => (prev === id ? null : prev)), 1800);
    } catch {
      setCopiedId(null);
    }
  }

  // 키는 발급 응답에서만 받으므로 키 파일도 이 화면에서만 만든다(브라우저 안에서, 서버에 다시 요청하지 않음).
  const fileName = keyFileName(issued ? issued.memberName : '');
  const paths = keyFilePaths(fileName);
  const setupCommand = currentKeyFileSetupCommand(paths.unix);
  const windowsSetupCommand = currentKeyFileSetupCommand(paths.windows);

  return (
    <div className="flex flex-col gap-4">
      {error && <ErrorAlert>{error}</ErrorAlert>}

      {removing && (
        <Card role="alertdialog" aria-label="팀원 내보내기 확인" className="ring-destructive/40">
          <CardHeader>
            <CardTitle>
              <h2 className="text-lg font-semibold">{removing.name} 님을 내보낼까요?</h2>
            </CardTitle>
          </CardHeader>
          <CardContent className="flex flex-col gap-3">
            <ul className="flex list-disc flex-col gap-1 pl-5 text-sm">
              <li>기록 키와 웹 로그인이 바로 막힙니다.</li>
              <li>지난 세션·직접 작업·댓글·리뷰·요약은 남고, 이름 옆에 '나간 팀원'이 보입니다.</li>
              <li>맡은 카드는 담당 없음이 됩니다.</li>
              <li>디스코드 알림에서 더는 부르지 않습니다.</li>
            </ul>
            <div className="flex gap-2">
              <Button
                type="button"
                variant="destructive"
                disabled={busyMemberId === removing.id}
                onClick={() => handleRemoveMember(removing)}
              >
                {busyMemberId === removing.id ? '내보내는 중…' : '내보내기'}
              </Button>
              <Button type="button" variant="ghost" onClick={() => setRemoving(null)}>
                취소
              </Button>
            </div>
          </CardContent>
        </Card>
      )}

      {issued && (
        <Card role="region" aria-label="발급된 기록 키 및 연결 안내" className="ring-primary/40">
          <CardHeader>
            <div className="flex flex-col items-start gap-1.5">
              <Badge variant="outline" className="border-signal-overlap/40 bg-signal-overlap-bg text-signal-overlap">
                1회만 표시
              </Badge>
              <CardTitle>
                <h2 className="text-lg font-semibold">{issued.memberName} 님의 기록 키가 발급되었습니다</h2>
              </CardTitle>
            </div>
            <CardAction>
              <Button type="button" variant="ghost" onClick={() => setIssued(null)}>
                닫기
              </Button>
            </CardAction>
          </CardHeader>
          <CardContent className="flex flex-col gap-4">
            <p className="text-muted-foreground">
              서버에는 이 키의 SHA-256 해시만 저장되므로 창을 닫으면 다시 볼 수 없습니다. 기존 키가 있었다면 즉시
              폐기됩니다.
            </p>

            <SecretBox
              label="기록 키"
              value={issued.key}
              actions={
                <>
                  <Button
                    type="button"
                    onClick={() => {
                      downloadKeyFile(issued.key, issued.memberName);
                      // 감사 기록에 '발급 화면에서 받음'을 남긴다(키 값은 보내지 않음). 실패해도 파일 받기는 막지 않는다.
                      api.keyFileDownloaded(me.team.id, issued.memberId, accessKey).catch(() => undefined);
                    }}
                  >
                    키 파일 받기
                  </Button>
                  <Button type="button" variant="outline" onClick={() => copy('raw-key', issued.key)}>
                    {copiedId === 'raw-key' ? '복사됨' : '키 복사'}
                  </Button>
                  <Button type="button" variant="ghost" onClick={() => onSwitchKey(issued.key)}>
                    이 기록 키로 화면 전환
                  </Button>
                </>
              }
            />

            <div className="flex flex-col gap-2">
              <h3 className="text-base font-semibold">{issued.memberName} 님이 붙여 넣을 설정 명령</h3>
              <ol className="flex list-decimal flex-col gap-3 pl-5">
                <li>
                  '키 파일 받기'로 받은 <Mono>{fileName}</Mono>을 {issued.memberName} 님에게 전달합니다.
                </li>
                <li>
                  팀 저장소 맨 위에서 아래 명령 하나를 실행합니다. 키 파일을 읽어 키(<Mono>.teamai/key</Mono>, 커밋되지
                  않음)와 서버·웹 주소(<Mono>.teamai/local.json</Mono>)를 넣고 git 훅을 켠 뒤, 이 컴퓨터의 에이전트별로
                  할 일과 서버 연결 결과를 알려 줍니다. 키 파일을 다른 곳에 두었으면 경로를 바꿉니다.
                  <p className="mt-2 text-sm font-medium">macOS·Linux</p>
                  <CommandLine
                    command={setupCommand}
                    copied={copiedId === 'cmd'}
                    onCopy={() => copy('cmd', setupCommand)}
                  />
                  <p className="mt-2 text-sm font-medium">Windows (Git Bash)</p>
                  <CommandLine
                    command={windowsSetupCommand}
                    copied={copiedId === 'cmd-win'}
                    onCopy={() => copy('cmd-win', windowsSetupCommand)}
                  />
                </li>
                <li>
                  AI를 쓰지 않는 팀원은 Git 훅으로 시작할 수 있습니다. IntelliJ 확장은 선택 사항입니다. 원문 공유·세션 요약 같은 선택 설정은{' '}
                  <Mono>.teamai/local.json</Mono>에서 바꿉니다.
                </li>
              </ol>
            </div>

            <p role="note" className="text-sm font-medium">
              설치가 끝나면 받은 키 파일은 지우세요. 메신저로 키 파일을 보낼 때는 개인 대화로만 보내세요.
            </p>
            <p className="text-sm text-muted-foreground">
              팀원에게 아래 시작하기 링크와 설정 명령을 개인 채널로 보냅니다.
            </p>
            <Button type="button" variant="outline" className="self-start"
              onClick={() => copy('invite', new URL('?tab=start', window.location.href).href)}>
              {copiedId === 'invite' ? '링크 복사됨' : '시작하기 링크 복사'}
            </Button>
            <PrivacyNotice compact />
          </CardContent>
        </Card>
      )}

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-lg font-semibold">팀원 목록 ({current.length}명)</h2>
            </CardTitle>
            <CardAction>
              <span className="text-sm text-muted-foreground">팀: {me.team.name}</span>
            </CardAction>
          </CardHeader>
          <CardContent>
            {current.length === 0 ? (
              <EmptyState>아직 등록된 팀원이 없습니다. 오른쪽에서 첫 팀원을 추가해 주세요.</EmptyState>
            ) : (
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>이름</TableHead>
                    <TableHead>에이전트</TableHead>
                    <TableHead>기록 키 상태</TableHead>
                    {isTeamAdmin && <TableHead>디스코드</TableHead>}
                    {isTeamAdmin && <TableHead>관리</TableHead>}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {current.map((m) => (
                    <TableRow key={m.id}>
                      <TableCell>
                        <strong>{m.name}</strong>
                        {me.member?.id === m.id && (
                          <Badge variant="secondary" className="ml-1">
                            나
                          </Badge>
                        )}
                        {m.kitOutdated && <KitOutdatedBadge version={m.kitVersion} />}
                      </TableCell>
                      <TableCell>
                        {isTeamAdmin ? (
                          <select
                            aria-label={`${m.name} 에이전트`}
                            className="h-7 rounded-lg border border-input bg-transparent px-2 text-sm focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none dark:bg-input/30"
                            value={m.agent}
                            disabled={busyMemberId === m.id}
                            onChange={(e) => void handleChangeAgent(m, e.target.value as AgentType)}
                          >
                            {AGENT_CHOICES.map((c) => (
                              <option key={c.value} value={c.value}>
                                {c.value === 'none' ? agentLabel('none') : c.label}
                              </option>
                            ))}
                          </select>
                        ) : (
                          <Badge variant="outline">{agentLabel(m.agent)}</Badge>
                        )}
                      </TableCell>
                      <TableCell>
                        {m.keyPrefix ? (
                          <span className="font-mono text-sm">
                            {m.keyPrefix}… <span className="text-muted-foreground">({formatShortTime(m.keyIssuedAt)})</span>
                          </span>
                        ) : (
                          <span className="text-sm text-muted-foreground">미발급</span>
                        )}
                      </TableCell>
                      {isTeamAdmin && (
                        <TableCell>
                          {m.discordUserId ? (
                            <span className="font-mono text-sm">{m.discordUserId}</span>
                          ) : (
                            <span className="text-sm text-muted-foreground">없음 (이름만)</span>
                          )}
                        </TableCell>
                      )}
                      {isTeamAdmin && (
                        <TableCell>
                          <Button
                            type="button"
                            variant="outline"
                            size="sm"
                            disabled={busyMemberId === m.id}
                            onClick={() => handleIssueKey(m.id)}
                          >
                            {busyMemberId === m.id ? '발급 중…' : m.keyPrefix ? '키 재발급' : '키 발급'}
                          </Button>
                          <Button
                            type="button"
                            variant="ghost"
                            size="sm"
                            className="ml-1"
                            disabled={busyMemberId === m.id}
                            onClick={() => setRemoving(m)}
                          >
                            내보내기
                          </Button>
                        </TableCell>
                      )}
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            )}
            {left.length > 0 && (
              <details className="mt-3">
                <summary className="cursor-pointer text-sm text-muted-foreground">나간 팀원 ({left.length}명)</summary>
                <ul className="mt-2 flex flex-col gap-1 text-sm" aria-label="나간 팀원 목록">
                  {left.map((m) => (
                    <li key={m.id}>
                      {m.name} <LeftBadge /> <span className="text-muted-foreground">({formatShortTime(m.removedAt)})</span>
                    </li>
                  ))}
                </ul>
              </details>
            )}
          </CardContent>
        </Card>

        <Card>
          {isTeamAdmin ? (
            <>
              <CardHeader>
                <CardTitle>
                  <h2 className="text-lg font-semibold">팀원 추가 및 기록 키 발급</h2>
                </CardTitle>
                <CardDescription>
                  추가하면 기록 키가 바로 발급돼요 · <HelpLink doc="team-keys">팀·키 도움말</HelpLink>
                </CardDescription>
              </CardHeader>
              <CardContent>
                <form onSubmit={handleAddMember} className="flex flex-col gap-3">
                  <div className="flex flex-col gap-1.5">
                    <Label htmlFor="member-name">팀원 이름</Label>
                    <Input
                      id="member-name"
                      type="text"
                      maxLength={50}
                      value={name}
                      onChange={(e) => setName(e.target.value)}
                      placeholder="예: 김민수"
                    />
                  </div>
                  <div className="flex flex-col gap-1.5">
                    <Label htmlFor="member-agent">사용 에이전트</Label>
                    <select
                      id="member-agent"
                      className="h-8 rounded-lg border border-input bg-transparent px-2.5 text-base focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none dark:bg-input/30"
                      value={agent}
                      onChange={(e) => setAgent(e.target.value as AgentType)}
                    >
                      {AGENT_CHOICES.map((c) => (
                        <option key={c.value} value={c.value}>
                          {c.label}
                        </option>
                      ))}
                    </select>
                    {agent === 'none' && (
                      <p className="text-sm text-muted-foreground">
                        AI 세션 대신 IntelliJ 편집과 Git 커밋으로 &lsquo;지금 작업 중&rsquo;·겹침에 보여요. 키는 똑같이 발급해요.
                      </p>
                    )}
                  </div>
                  <Button type="submit" disabled={submitting}>
                    {submitting ? '추가 및 키 발급 중…' : '팀원 추가하고 키 발급'}
                  </Button>
                </form>
              </CardContent>
            </>
          ) : (
            <>
              <CardHeader>
                <CardTitle>
                  <h2 className="text-lg font-semibold">내 훅 연결 방법</h2>
                </CardTitle>
                <CardDescription>
                  팀원 추가·키 재발급은 팀 키(<Mono>tai_t_...</Mono>)로 들어와야 돼요.
                </CardDescription>
              </CardHeader>
              <CardContent>
                <ol className="flex list-decimal flex-col gap-3 pl-5">
                  <li>
                    팀 저장소 맨 위에서 아래 명령의 <Mono>&lt;발급받은_기록_키&gt;</Mono>를 받은 기록 키로 바꿔
                    실행합니다.
                    <CommandLine
                      command={setupCommand}
                      copied={copiedId === 'member-cmd'}
                      onCopy={() => copy('member-cmd', setupCommand)}
                    />
                  </li>
                  <li>
                    <Mono>.teamai/key</Mono> 파일 대신 환경 변수 <Mono>TEAMAI_KEY</Mono>로 넣어도 동작합니다.
                  </li>
                </ol>
              </CardContent>
            </>
          )}
        </Card>
      </div>

      {!isTeamAdmin && me.member && (
        <MyDiscordIdCard
          member={members.find((m) => m.id === me.member?.id) ?? me.member}
          memberKey={accessKey}
          onSaved={onMembersChanged}
        />
      )}

      {!isTeamAdmin && me.member && <MyModelsCard memberKey={accessKey} myAgent={me.member.agent} />}

      {isTeamAdmin && (
        <Card role="region" aria-label="팀 키 재발급">
          <CardHeader>
            <CardTitle>
              <h2 className="text-lg font-semibold">팀 키</h2>
            </CardTitle>
            <CardDescription>
              새어 나갔을 때만 · 지금 팀 키는 바로 막히고 새 키는 한 번만 보여요
            </CardDescription>
          </CardHeader>
          <CardContent className="flex flex-col gap-3">
            {newTeamKey ? (
              <SecretBox
                label="새 팀 키"
                value={newTeamKey}
                actions={
                  <>
                    <Button type="button" variant="outline" onClick={() => copy('team-key', newTeamKey)}>
                      {copiedId === 'team-key' ? '복사됨' : '키 복사'}
                    </Button>
                    <Button type="button" variant="ghost" onClick={() => onSwitchKey(newTeamKey)}>
                      새 팀 키로 화면 전환
                    </Button>
                  </>
                }
              />
            ) : (
              <div>
                <Button type="button" variant="outline" disabled={reissuing} onClick={handleReissueTeamKey}>
                  {reissuing ? '재발급 중…' : '팀 키 재발급'}
                </Button>
              </div>
            )}
          </CardContent>
        </Card>
      )}

      {isTeamAdmin && <IntegrationKeyCard teamId={me.team.id} teamKey={accessKey} />}

      <ObservabilityCard key={me.team.id} teamId={me.team.id} accessKey={accessKey} canManage={isTeamAdmin} />

      {isTeamAdmin && <AlertSettingsCard teamId={me.team.id} teamKey={accessKey} />}

      {isTeamAdmin && <DigestSettingsCard teamId={me.team.id} teamKey={accessKey} />}

      {isTeamAdmin && <TeamDataCard team={me.team} accessKey={accessKey} />}

      {!issued && <PrivacyNotice compact />}
    </div>
  );
}
