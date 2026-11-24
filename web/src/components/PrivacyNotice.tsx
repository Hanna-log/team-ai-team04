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
              <strong>원문은 기본으로 보내지 않습니다.</strong> (
              <code>.teamai/local.json</code>에서 <code>&quot;sharePrompts&quot;: true</code>(원문 공유)를 직접 켠
              경우에만 팀원이 AI에게 보낸 프롬프트를 전송하며, AI의 답은 포함하지 않습니다.)
            </li>
            <li>원문 공유를 켠 원문은 같은 팀의 팀원과 팀 키로 함께 볼 수 있으며, 다른 팀에는 공개되지 않습니다.</li>
            <li>API 키·토큰·<code>password=</code> 패턴은 전송 전 훅과 서버에서 두 번 가려집니다.</li>
          </ul>
        </div>
      </div>
    </section>
  );
}
