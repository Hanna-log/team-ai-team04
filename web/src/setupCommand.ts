/**
 * 팀원이 저장소 맨 위에서 붙여 넣을 설정 명령(`bash .teamai/setup.sh ...`)을 만든다.
 * - 웹 주소: 지금 접속한 주소(origin)
 * - 서버 주소: 빌드 설정 `VITE_TEAMAI_SERVER_URL`이 있으면 그것, 없으면 웹과 같은 주소.
 *   개발 서버(`:5173`)로 접속했으면 개발 API 서버 `:8080`을 쓴다(Vite 프록시와 같은 규칙).
 */
export function teamAiUrls(origin: string, configuredServer?: string): { server: string; web: string } {
  const web = origin.replace(/\/+$/, '');
  if (configuredServer && configuredServer.trim()) {
    return { server: configuredServer.trim().replace(/\/+$/, ''), web };
  }
  try {
    const url = new URL(web);
    if (url.port === '5173') {
      url.port = '8080';
      return { server: url.origin, web };
    }
  } catch {
    // origin이 URL이 아니면 그대로 쓴다.
  }
  return { server: web, web };
}

function quote(value: string): string {
  return `'${value.replace(/'/g, `'\\''`)}'`;
}

export function buildSetupCommand(key: string, origin: string, configuredServer?: string): string {
  const { server, web } = teamAiUrls(origin, configuredServer);
  return `bash .teamai/setup.sh --server ${quote(server)} --web ${quote(web)} --key ${quote(key)}`;
}

export function currentSetupCommand(key: string): string {
  return buildSetupCommand(key, window.location.origin, import.meta.env.VITE_TEAMAI_SERVER_URL);
}
