import { cn } from '@/lib/utils';

interface PrivacyNoticeProps {
  compact?: boolean;
  /** 제목 단계. 접속 화면처럼 바로 위가 h1이면 2, 화면 안 상자 아래면 3(기본). 제목 단계를 건너뛰지 않는다. */
  headingLevel?: 2 | 3;
}

export function PrivacyNotice({ compact = false, headingLevel = 3 }: PrivacyNoticeProps) {
  const Heading = headingLevel === 2 ? 'h2' : 'h3';
  return (
    <section className={cn('rounded-md border bg-card p-4', compact && 'bg-muted')} aria-label="기록 및 공유 범위 안내">
      <Heading className="text-base font-semibold">무엇이 기록되고 무엇이 공유되나요?</Heading>
      <div className="mt-2 grid gap-4 md:grid-cols-2">
        <div className="flex flex-col gap-1.5">
          <strong className="w-fit rounded-sm bg-status-in-progress-bg px-1.5 text-xs font-medium text-status-in-progress">기본으로 기록되는 항목</strong>
          <ul className="flex list-disc flex-col gap-1 pl-5 text-sm text-muted-foreground">
            <li>이벤트 종류(세션 시작·프롬프트 제출·도구 실행·종료), 세션 ID, 시각</li>
            <li>사용한 도구 이름, 수정한 파일 경로, 테스트 명령과 결과(성공·실패)</li>
            <li>세션 종료 시 본인 환경에서 생성한 짧은 한국어 요약</li>
          </ul>
        </div>
        <div className="flex flex-col gap-1.5">
          <strong className="w-fit rounded-sm bg-status-done-bg px-1.5 text-xs font-medium text-status-done">기본으로 보내지 않는 항목</strong>
          <ul className="flex list-disc flex-col gap-1 pl-5 text-sm text-muted-foreground">
            <li>
              <strong>원문은 기본으로 보내지 않습니다.</strong> (
              <code className="font-mono">.teamai/local.json</code>에서 <code className="font-mono">&quot;sharePrompts&quot;: true</code>(원문 공유)를 직접 켠
              경우에만 팀원이 AI에게 보낸 프롬프트를 전송하며, AI의 답은 포함하지 않습니다.)
            </li>
            <li>원문 공유를 켠 원문은 같은 팀의 팀원과 팀 키로 함께 볼 수 있으며, 다른 팀에는 공개되지 않습니다.</li>
            <li>API 키·토큰·<code className="font-mono">password=</code> 패턴은 전송 전 훅과 서버에서 두 번 가려집니다.</li>
          </ul>
        </div>
      </div>
    </section>
  );
}
