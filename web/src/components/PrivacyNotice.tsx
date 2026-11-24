interface PrivacyNoticeProps {
  compact?: boolean;
}

export function PrivacyNotice({ compact = false }: PrivacyNoticeProps) {
  return (
    <section className={`privacy-box ${compact ? 'privacy-compact' : ''}`} aria-label="기록 및 공유 범위 안내">
      <h3>무엇이 기록되고 무엇이 공유되나요?</h3>
      <div className="privacy-grid">
        <div className="privacy-item">
          <strong className="privacy-tag tag-record">기본으로 기록되는 항목</strong>
          <ul>
            <li>이벤트 종류(세션 시작·프롬프트 제출·도구 실행·종료), 세션 ID, 시각</li>
            <li>사용한 도구 이름, 수정한 파일 경로, 테스트 명령과 결과(성공·실패)</li>
            <li>세션 종료 시 본인 환경에서 생성한 짧은 한국어 요약</li>
          </ul>
        </div>
        <div className="privacy-item">
          <strong className="privacy-tag tag-private">기본으로 보내지 않는 항목</strong>
          <ul>
            <li>
              <strong>프롬프트 원문은 기본으로 전송되지 않습니다.</strong> (
              <code>.teamai/local.json</code>에서 <code>&quot;sharePrompts&quot;: true</code>를 직접 켠 경우에만
              전송)
            </li>
            <li>원문을 보낸 경우에도 본인 개인 키로만 조회할 수 있고, 팀원·팀 키에는 요약만 보입니다.</li>
            <li>API 키·토큰·<code>password=</code> 패턴은 전송 전 훅과 서버에서 두 번 가려집니다.</li>
          </ul>
        </div>
      </div>
    </section>
  );
}
