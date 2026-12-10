import { useEffect, useState } from 'react';
import { Clock } from 'lucide-react';
import { api } from '../api';
import { formatDateTime } from '../format';
import { currentKeyFileSetupCommand, currentKitInstallCommand, currentSetupCommand, keyFileName, keyFilePaths } from '../setupCommand';
import type { MeResponse, MemberInfo, RecordStatus } from '../types';
import { CommandLine, ErrorAlert, HelpLink, Mono } from './common';
import { SessionCommands } from './SessionCommands';
import { MemberConnectionList } from './MemberConnectionList';
import { SignalNotice } from './SignalNotice';
import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

const CHECK_COMMAND = 'bash .teamai/setup.sh --check';
const SIGNALS = [
  ['diagnosticAt', '진단'],
  ['gitAt', 'Git'],
  ['intellijAt', 'IntelliJ'],
  ['aiAt', 'AI'],
  ['unknownAt', '판별 불가'],
] as const;

function Receipt({ record }: { record: RecordStatus }) {
  const actualReceipts = [record.gitAt, record.intellijAt, record.aiAt].filter((time) => time !== null);
  // The API returns canonical UTC instants. Removing Z keeps fractional seconds in order.
  const diagnosticTime = record.diagnosticAt?.replace(/Z$/, '');
  const confirmed = actualReceipts.some((time) => !diagnosticTime || time.replace(/Z$/, '') >= diagnosticTime);
  const unconfirmedLabel = record.unknownAt ? '실제 기록 수신 여부 판별 불가' : record.diagnosticAt ? '진단만 도착' : '미수신';
  return (
    <div className="flex flex-col items-start gap-1">
      {confirmed ? (
        <SignalNotice kind="check-passed" label="실제 첫 기록 도착" />
      ) : (
        <span className="inline-flex items-center gap-1 text-muted-foreground">
          <Clock aria-hidden="true" className="size-4" />
          {actualReceipts.length > 0 ? '최근 진단 이후 새 기록을 기다리는 중' : unconfirmedLabel}
        </span>
      )}
      <dl className="flex flex-wrap gap-x-4 gap-y-1">
        {SIGNALS.map(([field, label]) => record[field] && (
          <div key={field} className="flex gap-1 text-sm">
            <dt>{label}</dt><dd>{formatDateTime(record[field])}</dd>
          </div>
        ))}
      </dl>
      {record.unknownAt && <p className="text-sm text-muted-foreground">구버전 등에서 받은 일부 이벤트는 종류를 판별할 수 없습니다.</p>}
    </div>
  );
}

export function GettingStartedTab({ me, members, onOpenTeam, onOpenCheck }: {
  me: MeResponse;
  /** 지금 팀원(서버가 거른 목록) */
  members: MemberInfo[];
  onOpenTeam: () => void;
  onOpenCheck?: () => void;
}) {
  const [windows, setWindows] = useState(/Windows/i.test(navigator.userAgent));
  const [usesAi, setUsesAi] = useState(true);
  const [repository, setRepository] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [status, setStatus] = useState<RecordStatus[] | 'failed' | null>(null);
  const isMember = me.kind === 'MEMBER';

  useEffect(() => {
    if (!isMember) return;
    let active = true;
    api.githubIssueSettings(me.team.id, '').then((settings) => {
      const name = settings?.repository;
      if (active && name && /^[\w-]+\/[\w.-]+$/.test(name) && !/\/\.{1,2}$/.test(name)) {
        setRepository(name);
      }
    }).catch(() => {});
    return () => { active = false; };
  }, [me.team.id, isMember]);

  useEffect(() => {
    // 팀 키 화면은 아래 팀원별 연결 상태가 따로 읽는다.
    if (!isMember) return;
    let active = true;
    api.recordStatus(me.team.id).then((records) => {
      if (!Array.isArray(records) || (isMember && !records.some((record) => record.memberId === me.member?.id))) {
        throw new Error('Invalid record status');
      }
      if (active) setStatus(records);
    }).catch(() => {
      if (active) setStatus('failed');
    });
    return () => { active = false; };
  }, [me.team.id, me.member?.id, isMember, attempt]);

  const keyPaths = keyFilePaths(keyFileName(me.member?.name ?? '<내 이름>'));
  const command = currentKeyFileSetupCommand(windows ? keyPaths.windows : keyPaths.unix);
  const keyCommand = currentSetupCommand('<발급받은_기록_키>');
  const kitCommand = currentKitInstallCommand();
  const [keyCopied, setKeyCopied] = useState(false);
  const [kitCopied, setKitCopied] = useState(false);

  async function copyCommand() {
    try {
      await navigator.clipboard.writeText(command);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  async function copyKeyCommand() {
    try {
      await navigator.clipboard.writeText(keyCommand);
      setKeyCopied(true);
    } catch {
      setKeyCopied(false);
    }
  }

  async function copyKitCommand() {
    try {
      await navigator.clipboard.writeText(kitCommand);
      setKitCopied(true);
    } catch {
      setKitCopied(false);
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <Card>
        <CardHeader>
          <CardTitle><h2 className="text-lg font-semibold">시작하기</h2></CardTitle>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          {isMember ? (
            <>
              <div className="flex flex-wrap gap-4">
                <fieldset className="flex flex-wrap gap-3">
                  <legend className="font-medium">운영체제</legend>
                  <label><input type="radio" name="setup-os" checked={windows} onChange={() => setWindows(true)} /> Windows Git Bash</label>
                  <label><input type="radio" name="setup-os" checked={!windows} onChange={() => setWindows(false)} /> macOS</label>
                </fieldset>
                <fieldset className="flex flex-wrap gap-3">
                  <legend className="font-medium">AI 사용 여부</legend>
                  <label><input type="radio" name="setup-ai" checked={usesAi} onChange={() => setUsesAi(true)} /> AI 사용</label>
                  <label><input type="radio" name="setup-ai" checked={!usesAi} onChange={() => setUsesAi(false)} /> AI 미사용</label>
                </fieldset>
              </div>
              <ol className="flex list-decimal flex-col gap-3 pl-5">
                <li>
                  <strong>팀 저장소 최상위 폴더 열기</strong>
                  <p>{repository ? (
                    <><a className="underline" href={`https://github.com/${repository}`}>{repository}</a>에서 작업할 저장소를 확인합니다.</>
                  ) : '웹에서 저장소를 확인할 수 없으면 팀장에게 팀 저장소 주소를 받으세요.'}</p>
                  <p>팀장이 키트를 넣은 브랜치를 받아 <Mono>.teamai/setup.sh</Mono>가 있는 폴더를 엽니다.</p>
                  <p>{windows ? 'PowerShell 대신 Windows Git Bash에서 실행합니다.' : 'macOS 터미널에서 실행합니다.'}</p>
                </li>
                <li>
                  <strong>이 컴퓨터에 설정 적용</strong>
                  <p>팀장에게 개인 대화로 받은 키 파일(<Mono>teamai-key-…txt</Mono>)을 내려받고, 아래 명령의 <Mono>--key-file</Mono> 경로를 그 파일 위치로 맞춰 실행합니다.</p>
                  <CommandLine command={command} copied={copied} onCopy={copyCommand} />
                  <p>설치가 끝나면 받은 키 파일은 지우세요(설정이 지울지 물어봅니다. <Mono>--delete-key-file</Mono>을 붙이면 바로 지웁니다).</p>
                  <details>
                    <summary className="cursor-pointer">대안 · 키를 직접 붙여 넣기(<Mono>--key</Mono>)</summary>
                    <p>키 문자열만 받았다면 자리표시자를 그 키로 바꿔 실행합니다. 키가 셸 기록에 남을 수 있어 키 파일 방식을 권합니다.</p>
                    <CommandLine command={keyCommand} copied={keyCopied} onCopy={copyKeyCommand} />
                  </details>
                  <p>키 파일과 개인 키는 개인 대화에서만 다루고 커밋하거나 화면을 공유할 때 가립니다.</p>
                  {windows && <p>명령을 못 찾으면 Git Bash와 Python 3을 확인합니다. CRLF 오류가 나오면 작업 파일을 보관하고 팀장에게 LF로 받은 키트가 필요하다고 알려 주세요.</p>}
                  {usesAi && <p>저장소 최상위에서 평소 쓰는 AI를 엽니다. Codex는 처음 한 번 <Mono>/hooks</Mono>에서 훅을 신뢰하고, Antigravity는 <Mono>/hooks</Mono>에서 team-ai 훅을 확인합니다.</p>}
                  {usesAi && <SessionCommands />}
                </li>
                <li>
                  <strong>진단과 첫 기록 확인</strong>
                  <p><Mono>{CHECK_COMMAND}</Mono>을 실행한 뒤 아래 수신 상태를 새로고침합니다.</p>
                  <p>{usesAi ? 'AI에서 작업을 시작하거나 평소대로 로컬 Git 커밋을 만든 뒤 다시 확인합니다.' : '평소대로 로컬 Git 커밋을 만든 뒤 다시 확인합니다. 수신 확인만을 위한 커밋은 필요하지 않습니다.'}</p>
                </li>
              </ol>
              <details>
                <summary className="cursor-pointer font-medium">선택 사항 · IntelliJ ZIP 설치</summary>
                <p>설정 결과에 나온 배포 위치나 팀장에게서 ZIP과 <Mono>.sha256</Mono>을 같은 폴더에 받습니다.</p>
                <p><Mono>{windows ? 'sha256sum -c <ZIP 이름>.sha256' : 'shasum -a 256 -c <ZIP 이름>.sha256'}</Mono> 결과가 <Mono>OK</Mono>이면 Settings → Plugins → ⚙ → Install Plugin from Disk…에서 ZIP을 고르고 IntelliJ를 다시 시작합니다.</p>
                <p>팀 저장소를 열고 편집하면 IntelliJ 신호를 확인할 수 있습니다. 겹침은 IntelliJ 알림과 웹의 지금 작업 중에서 확인합니다.</p>
              </details>
            </>
          ) : (
            <>
              <div className="flex flex-col gap-2 rounded-md border p-3">
                <strong className="text-sm font-semibold">1단계 · 작업 저장소 루트에서 한 줄로 키트 설치</strong>
                <p className="text-sm text-muted-foreground">
                  팀 저장소 최상위 폴더에서 아래 명령을 실행한 뒤, 화면에 나오는 <Mono>git add</Mono> · <Mono>git commit</Mono> 명령으로 팀원들에게 공유하세요. 기존 설정과 팀 규칙은 덮어쓰지 않아요.
                </p>
                <CommandLine command={kitCommand} copied={kitCopied} onCopy={copyKitCommand} />
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <Button type="button" variant="outline" onClick={onOpenTeam}>팀원 초대 및 키 발급</Button>
                {onOpenCheck && <Button type="button" variant="ghost" onClick={onOpenCheck}>기록 연결 확인</Button>}
                <HelpLink doc="getting-started">팀장 준비 순서 도움말</HelpLink>
              </div>
              <MemberConnectionList teamId={me.team.id} members={members} onOpenTeam={onOpenTeam} />
            </>
          )}
        </CardContent>
      </Card>

      {isMember && <Card>
        <CardHeader>
          <CardTitle><h3 className="text-lg font-semibold">첫 기록 수신 확인</h3></CardTitle>
          <CardDescription>내 개인 키로 도착한 최신 기록이에요.</CardDescription>
          <CardAction>
            <Button type="button" variant="outline" disabled={status === null} onClick={() => {
              setStatus(null);
              setAttempt(attempt + 1);
            }}>수신 상태 새로고침</Button>
          </CardAction>
        </CardHeader>
        <CardContent className="flex flex-col gap-3" aria-live="polite">
          {status === null ? <p>수신 상태 확인 중…</p> : status === 'failed' ? (
            <ErrorAlert>수신 상태를 확인하지 못했습니다. 로그인과 서버 연결을 확인한 뒤 다시 시도해 주세요.</ErrorAlert>
          ) : (
            status.filter((record) => record.memberId === me.member?.id).map((record) => <Receipt key={record.memberId} record={record} />)
          )}
        </CardContent>
      </Card>}
    </div>
  );
}
