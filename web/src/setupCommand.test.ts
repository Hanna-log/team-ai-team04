import { describe, expect, it } from 'vitest';
import { buildSetupCommand, teamAiUrls } from './setupCommand';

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
});
