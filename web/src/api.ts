import type {
  ObservabilitySettings,
  ObservabilityView,
  RuleApproval,
  RulesOverview,
  RuleVersion,
  AgentModelCatalog,
  AgentModels,
  AlertSetting,
  AuditAction,
  AuditEntry,
  DataPolicy,
  TeamInfo,
  CardComment,
  CardThread,
  DigestSetting,
  DigestSettingInput,
  AgentType,
  EventView,
  IssuedKey,
  IntegrationKey,
  GitHubImportResult,
  GitHubIssue,
  GitHubIssueSettings,
  HomeView,
  MeResponse,
  RecordStatus,
  MemberInfo,
  SessionDetail,
  SessionItem,
  StructuredSummary,
  SummaryEdit,
  TeamCreated,
  CardStatusApi,
  NewWorkCard,
  WorkCard,
  WorkingNow,
} from './types';
import type { SearchResult } from './search';

/** 담당자 고르기에서 팀원 모두의 일(공통)을 뜻하는 값. */
export const EVERYONE = 'everyone';

export class ApiError extends Error {
  status: number;
  /** 화면이 갈래를 나눌 때 쓰는 서버의 짧은 이름(예: TEAM_DELETION_SCHEDULED). */
  code: string | null;

  constructor(status: number, message: string, code: string | null = null) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

/**
 * 웹 화면은 같은 주소의 세션 쿠키로 인증한다(키는 브라우저에 두지 않음). accessKey를 주면 Bearer 헤더를 붙인다(빈 값이면 쿠키만).
 */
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
    response = await fetch(path, { credentials: 'same-origin', ...options, headers });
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
    const code =
      data && typeof data === 'object' && 'code' in data && typeof (data as { code: unknown }).code === 'string'
        ? (data as { code: string }).code
        : null;
    throw new ApiError(response.status, serverMsg, code);
  }

  return data as T;
}

/** 파일 내려받기(세션 쿠키). 받은 내용을 브라우저에서 파일로 저장한다. */
async function download(path: string, fallbackName: string): Promise<void> {
  let response: Response;
  try {
    response = await fetch(path, { credentials: 'same-origin' });
  } catch {
    throw new ApiError(0, '서버에 연결할 수 없습니다. 서버 실행 상태를 확인해 주세요.');
  }
  if (!response.ok) {
    let message = `내려받기에 실패했습니다. (HTTP ${response.status})`;
    try {
      const data = (await response.json()) as { error?: unknown };
      if (typeof data.error === 'string') message = data.error;
    } catch {
      // 본문이 JSON이 아니면 기본 문구를 쓴다.
    }
    throw new ApiError(response.status, message);
  }
  const blob = await response.blob();
  const disposition = response.headers.get('Content-Disposition') ?? '';
  const name = /filename="?([^";]+)"?/.exec(disposition)?.[1] ?? fallbackName;
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export const api = {
  observability(teamId: string, key: string): Promise<ObservabilityView> {
    return request(`/api/teams/${teamId}/observability`, {}, key);
  },

  configureObservability(teamId: string, settings: ObservabilitySettings, key: string): Promise<null> {
    return request(`/api/teams/${teamId}/observability`, { method: 'PUT', body: JSON.stringify(settings) }, key);
  },

  issueObservabilityKey(teamId: string, key: string): Promise<{ key: string }> {
    return request(`/api/teams/${teamId}/observability/key`, { method: 'POST' }, key);
  },

  revokeObservabilityKey(teamId: string, key: string): Promise<null> {
    return request(`/api/teams/${teamId}/observability/key`, { method: 'DELETE' }, key);
  },

  /** 웹 로그인: 키를 한 번 보내고, 서버가 키가 아닌 세션 토큰을 httpOnly 쿠키로 내려 준다(ADR 0013). */
  login(key: string): Promise<null> {
    return request<null>('/api/session', { method: 'POST', body: JSON.stringify({ key: key.trim() }) });
  },

  /** 로그아웃: 서버 세션과 쿠키를 지운다. */
  logout(): Promise<null> {
    return request<null>('/api/session', { method: 'DELETE' });
  },

  createTeam(name: string): Promise<TeamCreated> {
    return request<TeamCreated>('/api/teams', {
      method: 'POST',
      body: JSON.stringify({ name }),
    });
  },

  getMe(key: string): Promise<MeResponse> {
    return request<MeResponse>('/api/me', { method: 'GET' }, key);
  },

  /** 팀원 목록. 기본은 나간 팀원까지(이름·'나간 팀원' 표시용), `current`면 지금 팀원만(담당자·@부르기·거르기 후보, 서버가 거른다). */
  listMembers(teamId: string, key: string, options: { current?: boolean } = {}): Promise<MemberInfo[]> {
    const query = options.current ? '?current=true' : '';
    return request<MemberInfo[]>(`/api/teams/${teamId}/members${query}`, { method: 'GET' }, key);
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

  /** 팀원의 에이전트 바꾸기(팀 키 전용). `none`이면 AI 안 씀(직접 작업만). */
  changeMemberAgent(teamId: string, memberId: string, agent: AgentType, teamKey: string): Promise<MemberInfo> {
    return request<MemberInfo>(
      `/api/teams/${teamId}/members/${memberId}/agent`,
      { method: 'PUT', body: JSON.stringify({ agent }) },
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

  /** 발급 화면에서 키 파일을 받았다고 감사 기록에 남긴다(파일은 브라우저에서 만든다). */
  keyFileDownloaded(teamId: string, memberId: string, teamKey: string): Promise<null> {
    return request<null>(`/api/teams/${teamId}/members/${memberId}/key-file-downloaded`, { method: 'POST' }, teamKey);
  },

  /** 감사 기록(팀 키 전용), 최근 순. action으로 종류를 거른다. */
  getAudit(teamId: string, action: AuditAction | null, key: string): Promise<AuditEntry[]> {
    const query = action ? `?action=${encodeURIComponent(action)}` : '';
    return request<AuditEntry[]>(`/api/teams/${teamId}/audit${query}`, { method: 'GET' }, key);
  },

  getDataPolicy(teamId: string, key: string): Promise<DataPolicy> {
    return request<DataPolicy>(`/api/teams/${teamId}/data-policy`, { method: 'GET' }, key);
  },

  /** 원문 보존 기간: 30·90·180일 또는 null(무기한). */
  savePromptRetention(teamId: string, days: number | null, key: string): Promise<DataPolicy> {
    return request<DataPolicy>(
      `/api/teams/${teamId}/data-policy`,
      { method: 'PUT', body: JSON.stringify({ promptRetentionDays: days }) },
      key,
    );
  },

  /** 팀 삭제 예정(팀 이름 확인). 모든 키가 바로 막히고 30일 뒤 실제로 지운다. */
  scheduleTeamDeletion(teamId: string, confirmName: string, key: string): Promise<DataPolicy> {
    return request<DataPolicy>(
      `/api/teams/${teamId}/deletion`,
      { method: 'POST', body: JSON.stringify({ confirmName }) },
      key,
    );
  },

  /** 팀원·키·설정은 남기고 기록만 모두 지운다(팀 이름 확인). 되돌릴 수 없다. */
  resetTeamRecords(teamId: string, confirmName: string, key: string): Promise<void> {
    return request<void>(
      `/api/teams/${teamId}/records-reset`,
      { method: 'POST', body: JSON.stringify({ confirmName }) },
      key,
    );
  },

  /** 삭제 예정 팀 되살리기: 막힌 팀 키를 본문으로 한 번 보낸다. */
  restoreTeam(teamKey: string): Promise<TeamInfo> {
    return request<TeamInfo>('/api/team-restore', { method: 'POST', body: JSON.stringify({ key: teamKey.trim() }) });
  },

  /** 팀 데이터 전체를 zip으로 받는다(팀 키 전용). */
  exportTeam(teamId: string): Promise<void> {
    return download(`/api/teams/${teamId}/export`, 'teamai-export.zip');
  },

  /** 팀원 내보내기(팀 키 전용). 키·로그인은 바로 막히고 기록은 '나간 팀원'으로 남는다. */
  removeMember(teamId: string, memberId: string, teamKey: string): Promise<void> {
    return request<void>(`/api/teams/${teamId}/members/${memberId}`, { method: 'DELETE' }, teamKey);
  },

  /** 팀 키 다시 발급. 옛 팀 키는 바로 쓸 수 없게 된다. */
  reissueTeamKey(teamId: string, teamKey: string): Promise<TeamCreated> {
    return request<TeamCreated>(`/api/teams/${teamId}/team-key`, { method: 'POST' }, teamKey);
  },

  /** 연동 키(GitHub Action용) 상태. 원문은 없다. */
  getIntegrationKey(teamId: string, teamKey: string): Promise<IntegrationKey> {
    return request<IntegrationKey>(`/api/teams/${teamId}/integration-key`, { method: 'GET' }, teamKey);
  },

  /** 연동 키 발급·재발급. 원문은 이 응답에서 한 번만 온다. 옛 연동 키는 바로 쓸 수 없게 된다. */
  issueIntegrationKey(teamId: string, teamKey: string): Promise<IntegrationKey> {
    return request<IntegrationKey>(`/api/teams/${teamId}/integration-key`, { method: 'POST' }, teamKey);
  },

  revokeIntegrationKey(teamId: string, teamKey: string): Promise<void> {
    return request<void>(`/api/teams/${teamId}/integration-key`, { method: 'DELETE' }, teamKey);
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

  recordStatus(teamId: string): Promise<RecordStatus[]> {
    return request(`/api/teams/${teamId}/record-status`);
  },

  getRecentEvents(memberKey: string, limit = 30): Promise<EventView[]> {
    return request<EventView[]>(`/v1/events/recent?limit=${limit}`, { method: 'GET' }, memberKey);
  },

  githubIssueSettings(teamId: string, key: string): Promise<GitHubIssueSettings> {
    return request(`/api/teams/${teamId}/github`, {}, key);
  },

  /** 이슈 번호별 실제 브랜치 이름(팀 브랜치 규칙으로 읽은 것). 서버가 읽지 못하면 빈 객체. */
  githubBranches(teamId: string, key: string): Promise<Record<string, string[]>> {
    return request(`/api/teams/${teamId}/github/branches`, {}, key);
  },

  searchGitHubIssues(teamId: string, query: string, key: string): Promise<GitHubIssue[]> {
    return request(`/api/teams/${teamId}/github/issues/search`, {
      method: 'POST',
      body: JSON.stringify({ query }),
    }, key);
  },

  importGitHubIssues(teamId: string, scope: 'all' | 'selected', key: string, numbers?: number[]): Promise<GitHubImportResult> {
    return request(`/api/teams/${teamId}/github/issues/import`, {
      method: 'POST',
      body: JSON.stringify({ scope, numbers }),
    }, key);
  },

  /** 가져온 이슈 중 아직 시작하지 않은 카드를 계획판에서 뺀다(GitHub 이슈는 그대로, 다시 가져올 수 있다). */
  cancelGitHubImport(teamId: string, cardIds: string[], key: string): Promise<{ hidden: number }> {
    return request(`/api/teams/${teamId}/github/issues/cancel-import`, { method: 'POST', body: JSON.stringify({ cardIds }) }, key);
  },

  /** GitHub 이슈 카드 여러 장의 담당자를 한 팀원으로(GitHub 이슈 담당자도 같이 바뀐다). memberId가 null이면 담당자 없음, EVERYONE이면 팀원 모두(공통). */
  assignGitHubCards(teamId: string, cardIds: string[], memberId: string | null, key: string): Promise<WorkCard[]> {
    return request(`/api/teams/${teamId}/github/issues/assignees`, {
      method: 'POST',
      body: JSON.stringify(memberId === EVERYONE ? { cardIds, everyone: true } : { cardIds, memberId }),
    }, key);
  },

  /** 저장소 이슈·PR과 계획판을 지금 바로 맞춘다(평소에는 서버가 5분마다 맞춘다). */
  syncGitHubIssues(teamId: string, key: string): Promise<{ added: number; updated: number; removed: number }> {
    return request(`/api/teams/${teamId}/github/issues/sync`, { method: 'POST' }, key);
  },

  connectGitHubIssue(teamId: string, issue: GitHubIssue, cardId: string | null, key: string): Promise<WorkCard> {
    const { repositoryId, id, number } = issue;
    return request(`/api/teams/${teamId}/github/issues`, {
      method: 'POST',
      body: JSON.stringify({ repositoryId, id, number, cardId }),
    }, key);
  },

  refreshGitHubIssue(cardId: string, key: string): Promise<WorkCard> {
    return request(`/api/cards/${cardId}/github/refresh`, { method: 'POST' }, key);
  },

  disconnectGitHubIssue(cardId: string, key: string): Promise<WorkCard> {
    return request(`/api/cards/${cardId}/github`, { method: 'DELETE' }, key);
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
  editCard(cardId: string, input: { title: string; description: string | null }, key: string): Promise<WorkCard> {
    return request<WorkCard>(`/api/cards/${cardId}`, { method: 'PATCH', body: JSON.stringify(input) }, key);
  },
  deleteCard(cardId: string, key: string): Promise<null> {
    return request<null>(`/api/cards/${cardId}`, { method: 'DELETE' }, key);
  },
  editSessionSummary(sessionPk: string, structured: StructuredSummary, memberKey: string): Promise<SessionItem> {
    return request<SessionItem>(
      `/api/sessions/${sessionPk}/summary`,
      { method: 'PATCH', body: JSON.stringify({ structured }) },
      memberKey,
    );
  },
  getSummaryEdits(sessionPk: string, key: string): Promise<SummaryEdit[]> {
    return request<SummaryEdit[]>(`/api/sessions/${sessionPk}/summary-edits`, { method: 'GET' }, key);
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
  getModelOptions(key: string): Promise<AgentModelCatalog> {
    return request<AgentModelCatalog>('/api/agent-model-options', { method: 'GET' }, key);
  },
  getMyModels(memberKey: string): Promise<AgentModels> {
    return request<AgentModels>('/api/me/models', { method: 'GET' }, memberKey);
  },
  saveMyModels(models: AgentModels, memberKey: string): Promise<AgentModels> {
    return request<AgentModels>('/api/me/models', { method: 'PUT', body: JSON.stringify(models) }, memberKey);
  },
  getRules(teamId: string, key: string): Promise<RulesOverview> {
    return request<RulesOverview>(`/api/teams/${teamId}/rules`, { method: 'GET' }, key);
  },
  approveRule(teamId: string, versionId: string, key: string): Promise<RuleApproval> {
    return request<RuleApproval>(`/api/teams/${teamId}/rules/versions/${versionId}/approve`, { method: 'POST' }, key);
  },
  /** 숨은 지시 의심을 확인 완료로 표시한다(팀 전체의 경고 띠에서 빠진다). */
  checkRuleFindings(teamId: string, versionId: string, key: string): Promise<void> {
    return request<void>(`/api/teams/${teamId}/rules/versions/${versionId}/check`, { method: 'POST' }, key);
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
  /** 홈(오늘) 화면을 한 번에 읽는다. */
  getHome(teamId: string, key: string): Promise<HomeView> {
    return request<HomeView>(`/api/teams/${teamId}/home`, { method: 'GET' }, key);
  },
  /** '나에게 온 것' 한 줄을 처리함(개인 키만). */
  markInboxDone(teamId: string, itemKey: string, memberKey: string): Promise<null> {
    return request<null>(`/api/teams/${teamId}/home/done`, { method: 'POST', body: JSON.stringify({ key: itemKey }) }, memberKey);
  },
  /** '받기' 되돌리기(본인만, 누른 뒤 잠깐). */
  undoInboxDone(teamId: string, itemKey: string, memberKey: string): Promise<null> {
    return request<null>(`/api/teams/${teamId}/home/done/undo`, { method: 'POST', body: JSON.stringify({ key: itemKey }) }, memberKey);
  },
  /** 겹침 '알고 진행': 카드 활동 기록에 '겹침 경고 뒤 계속 고침'을 남긴다(개인 키만). `undoIds`는 되돌리기에 쓴다. */
  continueOverlap(teamId: string, path: string, memberKey: string): Promise<{ recorded: number; undoIds?: string[] }> {
    return request(`/api/teams/${teamId}/home/overlaps/continue`, { method: 'POST', body: JSON.stringify({ path }) }, memberKey);
  },
  /** '알고 진행' 되돌리기(본인만, 누른 뒤 잠깐). */
  undoContinueOverlap(teamId: string, undoIds: string[], memberKey: string): Promise<null> {
    return request<null>(`/api/teams/${teamId}/home/overlaps/continue/undo`, { method: 'POST', body: JSON.stringify({ undoIds }) }, memberKey);
  },
  assignCard(cardId: string, assigneeId: string | null, key: string): Promise<WorkCard> {
    return request<WorkCard>(`/api/cards/${cardId}/assignee`, { method: 'PATCH', body: JSON.stringify({ assigneeId }) }, key);
  },
  /** 기록 검색(search/01). `params`는 q·file·member·kind·from·to·cursor·limit. */
  searchRecords(teamId: string, params: URLSearchParams, key: string, signal?: AbortSignal): Promise<SearchResult> {
    return request<SearchResult>(`/api/teams/${teamId}/search?${params.toString()}`, { method: 'GET', signal }, key);
  },
};
