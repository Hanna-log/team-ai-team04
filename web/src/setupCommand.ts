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

/** 키 파일 이름: `teamai-key-<팀원 이름>.txt`. 운영체제에서 문제 되는 글자는 `-`로 바꾼다(한글은 그대로). */
export function keyFileName(memberName: string): string {
  const safe = memberName
    .normalize('NFC')
    // eslint-disable-next-line no-control-regex
    .replace(/[\\/:*?"<>|\u0000-\u001f\u007f\s'`$!&;(){}[\]#%~^]+/g, '-')
    .replace(/-+/g, '-')
    .replace(/^[-.]+|[-.]+$/g, '')
    .slice(0, 60);
  return `teamai-key-${safe || 'member'}.txt`;
}

/** 키 파일 내용: 키 한 줄과 끝 줄바꿈. */
export function keyFileContent(key: string): string {
  return `${key.trim()}\n`;
}

/** 브라우저 안에서만 키 파일을 만들어 내려받는다(서버에 다시 요청하지 않는다). */
export function downloadKeyFile(key: string, memberName: string): string {
  const name = keyFileName(memberName);
  const url = URL.createObjectURL(new Blob([keyFileContent(key)], { type: 'text/plain;charset=utf-8' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  a.rel = 'noopener';
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
  return name;
}

export function keyFilePaths(fileName: string): { unix: string; windows: string } {
  return {
    unix: `~/Downloads/${fileName}`,
    windows: `/c/Users/<Windows 사용자 이름>/Downloads/${fileName}`,
  };
}

export function buildKeyFileSetupCommand(keyFilePath: string, origin: string, configuredServer?: string): string {
  const { server, web } = teamAiUrls(origin, configuredServer);
  return `bash .teamai/setup.sh --server ${quote(server)} --web ${quote(web)} --key-file ${quote(keyFilePath)}`;
}

export function currentKeyFileSetupCommand(keyFilePath: string): string {
  return buildKeyFileSetupCommand(keyFilePath, window.location.origin, import.meta.env.VITE_TEAMAI_SERVER_URL);
}

export function buildKitInstallCommand(origin: string, configuredServer?: string): string {
  const { server } = teamAiUrls(origin, configuredServer);
  return `curl -fsSL ${server}/downloads/install-kit.sh | bash -s -- --server ${quote(server)}`;
}

export function currentKitInstallCommand(): string {
  return buildKitInstallCommand(window.location.origin, import.meta.env.VITE_TEAMAI_SERVER_URL);
}
