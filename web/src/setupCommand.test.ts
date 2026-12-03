import { describe, expect, it } from 'vitest';
import { buildKeyFileSetupCommand, buildKitInstallCommand, buildSetupCommand, keyFileContent, keyFileName, keyFilePaths, teamAiUrls } from './setupCommand';

describe('설정 명령', () => {
  it('개발 웹(:5173)으로 접속하면 서버는 :8080', () => {
    expect(teamAiUrls('http://localhost:5173')).toEqual({ server: 'http://localhost:8080', web: 'http://localhost:5173' });
  });

  it('배포 주소는 서버와 웹이 같고, 서버 설정이 있으면 그것을 쓴다', () => {
    expect(teamAiUrls('https://team.example.com/')).toEqual({ server: 'https://team.example.com', web: 'https://team.example.com' });
    expect(teamAiUrls('https://team.example.com', 'https://api.example.com/')).toEqual({
      server: 'https://api.example.com',
      web: 'https://team.example.com',
    });
  });

  it('키와 주소를 따옴표로 감싼 명령 하나를 만든다', () => {
    expect(buildSetupCommand('tai_m_ABC', 'http://localhost:5173')).toBe(
      "bash .teamai/setup.sh --server 'http://localhost:8080' --web 'http://localhost:5173' --key 'tai_m_ABC'",
    );
  });

  it('키 파일 이름은 팀원 이름을 담되 운영체제에서 문제 되는 글자를 바꾼다', () => {
    expect(keyFileName('김승호')).toBe('teamai-key-김승호.txt');
    expect(keyFileName('a/b:c*d?"e<f>|g h')).toBe('teamai-key-a-b-c-d-e-f-g-h.txt');
    expect(keyFileName('..')).toBe('teamai-key-member.txt');
    expect(keyFileContent(' tai_m_FAKE ')).toBe('tai_m_FAKE\n');
  });

  it('--key-file 명령', () => {
    const paths = keyFilePaths('teamai-key-김승호.txt');
    expect(buildKeyFileSetupCommand(paths.unix, 'https://team.example.com')).toBe(
      "bash .teamai/setup.sh --server 'https://team.example.com' --web 'https://team.example.com' --key-file '~/Downloads/teamai-key-김승호.txt'",
    );
    expect(paths.windows).toBe('/c/Users/<Windows 사용자 이름>/Downloads/teamai-key-김승호.txt');
  });

  it('팀장용 원격 한 줄 키트 설치 명령을 만든다', () => {
    expect(buildKitInstallCommand('https://team.example.com/')).toBe(
      "curl -fsSL https://team.example.com/downloads/install-kit.sh | bash -s -- --server 'https://team.example.com'",
    );
    expect(buildKitInstallCommand('http://localhost:5173')).toBe(
      "curl -fsSL http://localhost:8080/downloads/install-kit.sh | bash -s -- --server 'http://localhost:8080'",
    );
  });
});
