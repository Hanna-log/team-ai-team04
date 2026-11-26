import type {
  RuleApproval,
  RulesOverview,
  RuleVersion,
  AlertSetting,
  CardComment,
  CardThread,
  DigestSetting,
  DigestSettingInput,
  AgentType,
  EventView,
  IssuedKey,
  MeResponse,
  MemberInfo,
  SessionDetail,
  SessionItem,
  TeamCreated,
  CardStatusApi,
  NewWorkCard,
  WorkCard,
  WorkingNow,
} from './types';

export class ApiError extends Error {
  status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

async function request<T>(path: string, options: RequestInit = {}, accessKey?: string): Promise<T> {
  const headers = new Headers(options.headers);
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (accessKey) {
    headers.set('Authorization', `Bearer ${accessKey.trim()}`);
  }

  let response: Response;
  try {
    response = await fetch(path, { ...options, headers });
  } catch {
    throw new ApiError(0, '서버에 연결할 수 없습니다. 서버 실행 상태를 확인해 주세요.');
  }

  const text = await response.text();
  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    const serverMsg =
      data && typeof data === 'object' && 'error' in data && typeof (data as { error: unknown }).error === 'string'
        ? (data as { error: string }).error
        : `요청에 실패했습니다. (HTTP ${response.status})`;
    throw new ApiError(response.status, serverMsg);
  }

  return data as T;
}

export const api = {
  createTeam(name: string): Promise<TeamCreated> {
    return request<TeamCreated>('/api/teams', {
      method: 'POST',
      body: JSON.stringify({ name }),
    });
  },

  getMe(key: string): Promise<MeResponse> {
    return request<MeResponse>('/api/me', { method: 'GET' }, key);
  },

  listMembers(teamId: string, key: string): Promise<MemberInfo[]> {
    return request<MemberInfo[]>(`/api/teams/${teamId}/members`, { method: 'GET' }, key);
  },

  addMember(teamId: string, name: string, agent: AgentType, teamKey: string): Promise<MemberInfo> {
    return request<MemberInfo>(
      `/api/teams/${teamId}/members`,
      {
        method: 'POST',
        body: JSON.stringify({ name, agent }),
      },
      teamKey,
    );
  },

  issueKey(teamId: string, memberId: string, teamKey: string): Promise<IssuedKey> {
    return request<IssuedKey>(
      `/api/teams/${teamId}/members/${memberId}/keys`,
      { method: 'POST' },
      teamKey,
    );
  },

  /** 팀 키 다시 발급. 옛 팀 키는 바로 쓸 수 없게 된다. */
  reissueTeamKey(teamId: string, teamKey: string): Promise<TeamCreated> {
    return request<TeamCreated>(`/api/teams/${teamId}/team-key`, { method: 'POST' }, teamKey);
  },

  listSessions(teamId: string, key: string, memberId?: string | null, limit = 50): Promise<SessionItem[]> {
    const params = new URLSearchParams({ limit: String(limit) });
    if (memberId) {
      params.set('memberId', memberId);
    }
    return request<SessionItem[]>(`/api/teams/${teamId}/sessions?${params.toString()}`, { method: 'GET' }, key);
  },

  getSessionDetail(sessionPk: string, key: string): Promise<SessionDetail> {
    return request<SessionDetail>(`/api/sessions/${sessionPk}`, { method: 'GET' }, key);
  },

  getRecentEvents(memberKey: string, limit = 30): Promise<EventView[]> {
    return request<EventView[]>(`/v1/events/recent?limit=${limit}`, { method: 'GET' }, memberKey);
  },

  listCards(teamId: string, key: string): Promise<WorkCard[]> {
    return request<WorkCard[]>(`/api/teams/${teamId}/cards`, { method: 'GET' }, key);
  },

  getCard(cardId: string, key: string): Promise<WorkCard> {
    return request<WorkCard>(`/api/cards/${cardId}`, { method: 'GET' }, key);
  },

  createCard(teamId: string, card: NewWorkCard, key: string): Promise<WorkCard> {
    return request<WorkCard>(`/api/teams/${teamId}/cards`, { method: 'POST', body: JSON.stringify(card) }, key);
  },

  moveCard(cardId: string, status: CardStatusApi, key: string): Promise<WorkCard> {
    return request<WorkCard>(`/api/cards/${cardId}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }, key);
  },
  getDigest(teamId: string, teamKey: string): Promise<DigestSetting> {
    return request<DigestSetting>(`/api/teams/${teamId}/digest`, { method: 'GET' }, teamKey);
  },
  saveDigest(teamId: string, input: DigestSettingInput, teamKey: string): Promise<DigestSetting> {
    return request<DigestSetting>(`/api/teams/${teamId}/digest`, { method: 'PATCH', body: JSON.stringify(input) }, teamKey);
  },
  testDigest(teamId: string, teamKey: string): Promise<{ messages: number }> {
    return request<{ messages: number }>(`/api/teams/${teamId}/digest/test`, { method: 'POST' }, teamKey);
  },
  getAlerts(teamId: string, teamKey: string): Promise<AlertSetting> {
    return request<AlertSetting>(`/api/teams/${teamId}/alerts`, { method: 'GET' }, teamKey);
  },
  getCardThread(cardId: string, key: string): Promise<CardThread> {
    return request<CardThread>(`/api/cards/${cardId}/thread`, { method: 'GET' }, key);
  },
  writeComment(cardId: string, body: string, memberKey: string): Promise<CardComment> {
    return request<CardComment>(`/api/cards/${cardId}/comments`, { method: 'POST', body: JSON.stringify({ body }) }, memberKey);
  },
  editComment(commentId: string, body: string, memberKey: string): Promise<CardComment> {
    return request<CardComment>(`/api/comments/${commentId}`, { method: 'PATCH', body: JSON.stringify({ body }) }, memberKey);
  },
  deleteComment(commentId: string, memberKey: string): Promise<null> {
    return request<null>(`/api/comments/${commentId}`, { method: 'DELETE' }, memberKey);
  },
  saveAlerts(teamId: string, input: Partial<Pick<AlertSetting, 'overlap' | 'rules' | 'check' | 'mention'>>, teamKey: string): Promise<AlertSetting> {
    return request<AlertSetting>(`/api/teams/${teamId}/alerts`, { method: 'PATCH', body: JSON.stringify(input) }, teamKey);
  },
  testAlerts(teamId: string, teamKey: string): Promise<{ sent: boolean }> {
    return request<{ sent: boolean }>(`/api/teams/${teamId}/alerts/test`, { method: 'POST' }, teamKey);
  },
  saveMyDiscordId(discordUserId: string | null, memberKey: string): Promise<MemberInfo> {
    return request<MemberInfo>('/api/me/discord', { method: 'PUT', body: JSON.stringify({ discordUserId }) }, memberKey);
  },
  getRules(teamId: string, key: string): Promise<RulesOverview> {
    return request<RulesOverview>(`/api/teams/${teamId}/rules`, { method: 'GET' }, key);
  },
  approveRule(teamId: string, versionId: string, key: string): Promise<RuleApproval> {
    return request<RuleApproval>(`/api/teams/${teamId}/rules/versions/${versionId}/approve`, { method: 'POST' }, key);
  },
  getRuleHistory(teamId: string, path: string, key: string): Promise<RuleVersion[]> {
    return request<RuleVersion[]>(
      `/api/teams/${teamId}/rules/history?path=${encodeURIComponent(path)}`,
      { method: 'GET' },
      key,
    );
  },
  getWorkingNow(teamId: string, key: string, path?: string): Promise<WorkingNow> {
    const query = path ? `?path=${encodeURIComponent(path)}` : '';
    return request<WorkingNow>(`/api/teams/${teamId}/working-now${query}`, { method: 'GET' }, key);
  },
  assignCard(cardId: string, assigneeId: string | null, key: string): Promise<WorkCard> {
    return request<WorkCard>(`/api/cards/${cardId}/assignee`, { method: 'PATCH', body: JSON.stringify({ assigneeId }) }, key);
  },
};
