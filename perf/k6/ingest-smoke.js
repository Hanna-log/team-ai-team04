import http from 'k6/http';
import { check, fail, sleep } from 'k6';

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const MEMBER_COUNT = 6;
const SESSION_LEN = 12;
const BATCH_EVERY = 5;

export const options = {
  vus: MEMBER_COUNT,
  duration: '30s',
  thresholds: {
    'http_req_failed{endpoint:events_single}': ['rate<0.01'],
    'http_req_failed{endpoint:events_batch}': ['rate<0.01'],
    'http_req_duration{endpoint:events_single}': ['p(95)<300'],
    'http_req_duration{endpoint:events_batch}': ['p(95)<300'],
    'checks{endpoint:events_single}': ['rate>0.99'],
    'checks{endpoint:events_batch}': ['rate>0.99'],
  },
};

export function setup() {
  const runId = Date.now().toString(36);
  const jsonHeaders = { 'Content-Type': 'application/json' };

  const teamRes = http.post(
    `${BASE_URL}/api/teams`,
    JSON.stringify({ name: `k6-수집스모크팀-${runId}` }),
    { headers: jsonHeaders, tags: { endpoint: 'setup' } }
  );
  if (teamRes.status !== 200 && teamRes.status !== 201) {
    fail(`팀 생성 실패 (status=${teamRes.status}): ${teamRes.body}`);
  }
  const team = teamRes.json();

  const teamAuthHeaders = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${team.teamKey}`,
  };

  const members = [];
  for (let i = 1; i <= MEMBER_COUNT; i++) {
    const memberRes = http.post(
      `${BASE_URL}/api/teams/${team.id}/members`,
      JSON.stringify({ name: `스모크팀원${i}`, agent: 'claude-code' }),
      { headers: teamAuthHeaders, tags: { endpoint: 'setup' } }
    );
    if (memberRes.status !== 200 && memberRes.status !== 201) {
      fail(`팀원 추가 실패 (status=${memberRes.status}): ${memberRes.body}`);
    }
    const member = memberRes.json();

    const keyRes = http.post(
      `${BASE_URL}/api/teams/${team.id}/members/${member.id}/keys`,
      null,
      { headers: teamAuthHeaders, tags: { endpoint: 'setup' } }
    );
    if (keyRes.status !== 200 && keyRes.status !== 201) {
      fail(`기록 키 발급 실패 (status=${keyRes.status}): ${keyRes.body}`);
    }
    const issued = keyRes.json();
    members.push({ id: member.id, name: member.name, key: issued.key });
  }

  return { baseUrl: BASE_URL, runId, teamId: team.id, members };
}

function buildSingleEvent(runId, vu, iter) {
  const sessionSeq = Math.floor(iter / SESSION_LEN);
  const step = iter % SESSION_LEN;
  const sessionId = `k6-${runId}-m${vu}-s${sessionSeq}`;
  const eventId = `ev-${runId}-m${vu}-i${iter}`;
  const now = new Date().toISOString();

  if (step === 0) {
    return {
      eventId,
      event: 'SessionStart',
      agent: 'claude-code',
      sessionId,
      occurredAt: now,
      source: 'startup',
    };
  }
  if (step === 1 || step === 6) {
    return {
      eventId,
      event: 'UserPromptSubmit',
      agent: 'claude-code',
      sessionId,
      occurredAt: now,
      prompt: vu % 2 === 0 ? '수집 API 응답 지연 확인해줘. 테스트용 token=smoke_secret_123 포함' : null,
    };
  }
  if (step === 2) {
    return {
      eventId,
      event: 'PostToolUse',
      agent: 'claude-code',
      sessionId,
      occurredAt: now,
      toolName: 'Read',
      filePath: 'server/src/main/java/dev/teamai/ingest/EventService.java',
    };
  }
  if (step === 3 || step === 7 || step === 8) {
    return {
      eventId,
      event: 'PostToolUse',
      agent: 'claude-code',
      sessionId,
      occurredAt: now,
      toolName: step === 7 ? 'Write' : 'Edit',
      filePath: `server/src/main/java/dev/teamai/sample/File${(step % 3) + 1}.java`,
    };
  }
  if (step === 4 || step === 9) {
    return {
      eventId,
      event: 'PostToolUse',
      agent: 'claude-code',
      sessionId,
      occurredAt: now,
      toolName: 'Bash',
      testCommand: './gradlew test',
      testResult: 'passed',
    };
  }
  if (step === 5) {
    return {
      eventId,
      event: 'PostToolUseFailure',
      agent: 'claude-code',
      sessionId,
      occurredAt: now,
      toolName: 'Bash',
      testCommand: './gradlew check',
      testResult: 'failed',
    };
  }
  if (step === 10) {
    return {
      eventId,
      event: 'Stop',
      agent: 'claude-code',
      sessionId,
      occurredAt: now,
    };
  }
  return {
    eventId,
    event: 'SessionEnd',
    agent: 'claude-code',
    sessionId,
    occurredAt: now,
    reason: 'exit',
  };
}

function buildOutboxReplayBatch(runId, vu, iter, duplicateEvent) {
  const outboxSessionId = `k6-outbox-${runId}-m${vu}-b${Math.floor(iter / BATCH_EVERY)}`;
  const t0 = Date.now() - 5000;
  const iso = (offsetMs) => new Date(t0 + offsetMs).toISOString();
  const prefix = `ob-${runId}-m${vu}-i${iter}`;

  return [
    duplicateEvent,
    {
      eventId: `${prefix}-1`,
      event: 'SessionStart',
      agent: 'claude-code',
      sessionId: outboxSessionId,
      occurredAt: iso(0),
      source: 'startup',
    },
    {
      eventId: `${prefix}-2`,
      event: 'UserPromptSubmit',
      agent: 'claude-code',
      sessionId: outboxSessionId,
      occurredAt: iso(500),
      prompt: null,
    },
    {
      eventId: `${prefix}-3`,
      event: 'PostToolUse',
      agent: 'claude-code',
      sessionId: outboxSessionId,
      occurredAt: iso(1000),
      toolName: 'Edit',
      filePath: `web/src/OutboxView${vu}.tsx`,
    },
    {
      eventId: `${prefix}-4`,
      event: 'PostToolUse',
      agent: 'claude-code',
      sessionId: outboxSessionId,
      occurredAt: iso(1500),
      toolName: 'Bash',
      testCommand: 'npm test',
      testResult: 'passed',
    },
    {
      eventId: `${prefix}-5`,
      event: 'SessionEnd',
      agent: 'claude-code',
      sessionId: outboxSessionId,
      occurredAt: iso(2000),
      reason: 'exit',
    },
  ];
}

export default function (data) {
  const member = data.members[(__VU - 1) % data.members.length];
  const headers = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${member.key}`,
  };

  const singlePayload = buildSingleEvent(data.runId, __VU, __ITER);
  const singleRes = http.post(
    `${data.baseUrl}/v1/events`,
    JSON.stringify(singlePayload),
    { headers, timeout: '3s', tags: { endpoint: 'events_single' } }
  );

  check(
    singleRes,
    {
      'POST /v1/events 202 응답': (r) => r.status === 202,
      'POST /v1/events accepted=1': (r) => r.status === 202 && r.json('accepted') === 1,
    },
    { endpoint: 'events_single' }
  );

  if (__ITER % BATCH_EVERY === BATCH_EVERY - 1) {
    const batchPayload = buildOutboxReplayBatch(data.runId, __VU, __ITER, singlePayload);
    const batchRes = http.post(
      `${data.baseUrl}/v1/events/batch`,
      JSON.stringify(batchPayload),
      { headers, timeout: '3s', tags: { endpoint: 'events_batch' } }
    );

    check(
      batchRes,
      {
        'POST /v1/events/batch 202 응답': (r) => r.status === 202,
        'POST /v1/events/batch 신규 5건·중복 1건 처리': (r) =>
          r.status === 202 && r.json('accepted') === 5 && r.json('duplicates') === 1 && r.json('rejected') === 0,
      },
      { endpoint: 'events_batch' }
    );
  }

  sleep(0.2);
}
