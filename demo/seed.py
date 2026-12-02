#!/usr/bin/env python3
"""시연 팀 "캡스톤 · 스터디룸 예약 (시연)"을 공개 API만으로 만든다(demo/STORY.md의 이야기).

  python3 demo/seed.py --server http://localhost:8080
  python3 demo/seed.py --server https://team-ai.example --reset   # 같은 시연 팀을 지우고(삭제 예정) 다시 만든다

- 키는 ~/.config/teamai/demo-02.json(권한 600)에만 저장하고 화면에 찍지 않는다.
- 시각은 '지금' 기준이다. 그제·어제는 정해진 시각(서울 시간), 오늘은 '몇 분 전'으로 넣는다. 시연 당일 낮에 돌린다.
- 댓글·담당자 바꾸기·팀원 내보내기·규칙 승인은 서버가 받은 때로 남는다(과거 시각을 받지 않는 API).
"""
import argparse
import datetime as dt
import hashlib
import random
import sys
from zoneinfo import ZoneInfo

import demo_api as d
from demo_api import J, W, RESERVATION_ENTITY, RESERVATION_SERVICE

STANDARDS = ".teamai/standards.md"
STANDARDS_V1 = """# 팀 규칙 (스터디룸 예약)

- 계층: controller → service → repository. controller에서 repository를 바로 부르지 않는다
- 커밋 메시지: [#카드번호] 한 일
- API 오류는 ErrorResponse(code, message) 형식으로 돌려준다
- 테스트 없는 PR은 올리지 않는다
"""
STANDARDS_V2 = STANDARDS_V1 + "- 날짜·시간은 서버에서 Asia/Seoul로 다루고 API는 ISO-8601(+09:00)로 주고받는다\n"

PEOPLE = [
    ("김예준", "claude-code"),
    ("박서연", "codex"),
    ("이도윤", "antigravity"),
    # 최하린은 AI를 쓰지 않는다. 팀원 등록에는 에이전트 칸이 필요해 기본값을 두고, 기록은 IntelliJ·git 직접 작업만 보낸다.
    ("최하린", "claude-code"),
    ("정민호", "claude-code"),
]


def rule_file(content):
    return [{"path": STANDARDS, "hash": hashlib.sha256(content.encode()).hexdigest()[:16], "content": content,
             "truncated": False}]


class Seeder:
    def __init__(self, api, tz):
        self.api = api
        self.tz = tz
        self.now = d.now()
        local_now = self.now.astimezone(tz)
        self.today0 = local_now.replace(hour=0, minute=0, second=0, microsecond=0)

    # ── 시각 ──
    def day(self, days_ago, hhmm):
        h, m = map(int, hhmm.split(":"))
        return (self.today0 - dt.timedelta(days=days_ago)).replace(hour=h, minute=m)

    def ago(self, minutes):
        """오늘 '몇 분 전'. 자정을 넘기지 않게 오늘 00:05보다 앞으로 가지 않는다."""
        return max(self.now - dt.timedelta(minutes=minutes), self.today0 + dt.timedelta(minutes=5))

    # ── 이벤트 ──
    def ev(self, m, event, sid, when, agent=None, **kw):
        self.api.event(m["key"], event, sid, when, agent or m["agent"], kitVersion=d.KIT_VERSION, **kw)

    def ai_session(self, m, card, start, edits, summary=None, tests=(), close=True, arch=None, rules=None,
                   step=4):
        """AI 세션 하나: 시작 → (프롬프트, 고치기)… → 테스트 → Stop(바뀐 파일) → 검사 → 끝 → 정해진 칸 요약."""
        sid = f"{m['agent']}-{random.getrandbits(48):012x}"
        t = start
        self.ev(m, "SessionStart", sid, t, cardId=card["id"], source="startup")
        for f in edits:
            t += dt.timedelta(minutes=step)
            self.ev(m, "UserPromptSubmit", sid, t)
            t += dt.timedelta(minutes=1)
            self.ev(m, "PostToolUse", sid, t, toolName="Edit", filePath=f)
        for cmd, result in tests:
            t += dt.timedelta(minutes=2)
            self.ev(m, "PostToolUse", sid, t, toolName="Bash", testCommand=cmd, testResult=result)
        t += dt.timedelta(minutes=1)
        self.ev(m, "Stop", sid, t, changedFiles=list(dict.fromkeys(edits)), ruleFiles=rules)
        if arch:
            self.ev(m, "ArchCheck", sid, t + dt.timedelta(seconds=20), archCheck=arch)
        if close:
            self.ev(m, "SessionEnd", sid, t + dt.timedelta(minutes=1), reason="exit",
                    changedFiles=list(dict.fromkeys(edits)))
        if summary:
            self.api.call("POST", f"/v1/sessions/{sid}/summary", m["key"], {"structured": summary})
        return sid

    def commit(self, m, when, message, files, branch):
        h = hashlib.sha1(f"{message}{when.isoformat()}".encode()).hexdigest()[:7]
        self.ev(m, "HumanWork", "git-human-work", when, agent="git", source="git-hook", changedFiles=[],
                commit={"hash": h, "message": message, "branch": branch, "files": files})

    def ide_editing(self, m, files):
        self.api.call("POST", "/v1/events", m["key"], {
            "eventId": f"ide-{d.uuid.uuid4()}", "event": "HumanWork", "agent": "intellij", "sessionId": "ide-editing",
            "occurredAt": d.iso(d.now()), "changedFiles": files, "kitVersion": d.KIT_VERSION})

    def comment(self, card, m, body):
        self.api.call("POST", f"/api/cards/{card['id']}/comments", m["key"], {"body": body})


def existing_team(api, server):
    """키 파일에 이 서버의 시연 팀이 있고 서버에서 아직 살아 있으면 그 칸을 돌려준다."""
    entry = d.load_all()["servers"].get(server.rstrip("/"))
    if not entry:
        return None
    me = api.call("GET", "/api/me", entry["teamKey"], ok_404=True)
    if not me or me.get("_status"):
        return None
    return entry


def main():
    p = argparse.ArgumentParser(description="시연 팀 만들기(공개 API만 씀)")
    p.add_argument("--server", default=d.DEFAULT_SERVER, help=f"대상 서버 주소(기본 {d.DEFAULT_SERVER})")
    p.add_argument("--reset", action="store_true", help="이 서버의 시연 팀을 삭제 예정으로 두고 다시 만든다")
    p.add_argument("--name", default=d.TEAM_NAME, help="팀 이름(기본: 캡스톤 · 스터디룸 예약 (시연))")
    p.add_argument("--tz", default="Asia/Seoul", help="그제·어제 시각을 정할 시간대(기본 Asia/Seoul)")
    args = p.parse_args()
    server = args.server.rstrip("/")
    api = d.Api(server)

    old = existing_team(api, server)
    if old and not args.reset:
        sys.exit(f"이미 시연 팀 '{old['teamName']}'이 {server}에 있어요(키 파일 {d.KEY_FILE}).\n"
                 f"지우고 다시 만들려면 --reset 을 붙여요.")
    if old and args.reset:
        api.call("POST", f"/api/teams/{old['teamId']}/deletion", old["teamKey"], {"confirmName": old["teamName"]})
        print(f"옛 시연 팀을 삭제 예정으로 두었어요(30일 뒤 실제 삭제, 그동안 키는 모두 막혀요).")

    s = Seeder(api, ZoneInfo(args.tz))

    # ── 팀·팀원·키 ──
    team = api.call("POST", "/api/teams", None, {"name": args.name})
    tid, tk = team["id"], team["teamKey"]
    M = {}
    for name, agent in PEOPLE:
        m = api.call("POST", f"/api/teams/{tid}/members", tk, {"name": name, "agent": agent})
        k = api.call("POST", f"/api/teams/{tid}/members/{m['id']}/keys", tk)
        M[name] = {"id": m["id"], "name": name, "agent": agent, "key": k["key"]}
    api.call("POST", f"/api/teams/{tid}/members/{M['김예준']['id']}/key-file-downloaded", tk)
    integration = api.call("POST", f"/api/teams/{tid}/integration-key", tk)
    entry = {"teamId": tid, "teamName": team["name"], "teamKey": tk, "integrationKey": integration["key"],
             "members": {n: {"id": v["id"], "agent": v["agent"], "key": v["key"]} for n, v in M.items()}}
    d.save(server, entry)  # 중간에 멈춰도 키는 남게 바로 저장한다.
    kim, park, lee, choi, jung = (M[n] for n in ("김예준", "박서연", "이도윤", "최하린", "정민호"))

    # 기록 연결 확인(설치 점검): 모두 같은 키트 버전
    for m in M.values():
        api.call("POST", "/v1/events", m["key"], {"eventId": str(d.uuid.uuid4()), "event": "SetupCheck",
                                                   "sessionId": "setup-check", "occurredAt": d.iso(s.day(2, "09:40")),
                                                   "kitVersion": d.KIT_VERSION})

    # ── 카드 ──
    def card(title, desc, who, scope, due_days):
        due = (s.today0 + dt.timedelta(days=due_days)).date().isoformat()
        return api.call("POST", f"/api/teams/{tid}/cards", tk, {
            "title": title, "description": desc, "assigneeId": who["id"] if who else None, "dueDate": due,
            "fileScope": scope})

    c1 = card("로그인·회원가입 API", "이메일 로그인, JWT 발급, 회원가입 입력 검사.", kim, [f"{J}/auth/**"], -1)
    c2 = card("예약 API (만들기·취소)", "스터디룸 예약 만들기·취소 API. 취소는 시작 30분 전까지. 관리자는 시간 제한 없이 취소(사유 필수).",
              kim, [f"{J}/reservation/**"], 2)
    c3 = card("예약 목록·검색", "내 예약 목록, 날짜·방·인원으로 빈 방 찾기. 목록 화면 포함.", park,
              [f"{J}/search/**", f"{W}/reservations/**"], 3)
    c4 = card("예약 알림 재시도", "예약 확정·취소 메일. 보내기 실패하면 다시 보낸다.", lee, [f"{J}/notification/**"], 4)
    c5 = card("관리자 화면", "방 관리, 전체 예약 표, 강제 취소(사유 필수).", choi, [f"{J}/admin/**", f"{W}/admin/**"], 4)
    c6 = card("결제 연동", "토스페이먼츠 테스트 결제: 승인 콜백, 결제 실패 시 예약 되돌리기, 환불.", jung, [f"{J}/payment/**"], 5)
    c7 = card("발표 자료·시연 영상", "최종 발표 10분, 시연 영상 3분.", None, ["docs/presentation/**"], 7)
    for c in (c1, c2, c3, c4, c5, c6):
        api.call("PATCH", f"/api/cards/{c['id']}/status", tk, {"status": "IN_PROGRESS"})

    # ── 그제 ──
    s.ai_session(kim, c1, s.day(2, "10:10"),
                 [f"{J}/auth/AuthController.java", f"{J}/auth/AuthService.java", f"{J}/auth/JwtProvider.java"],
                 tests=[("./gradlew test --tests *Auth*", "passed")], rules=rule_file(STANDARDS_V1),
                 arch={"result": "passed", "summary": "계층 규칙 통과", "durationMs": 7900},
                 summary={"headline": "로그인·회원가입 API를 끝냈어요", "status": "done",
                          "done": ["POST /auth/login, /auth/signup", "JWT 발급·검증", "인증 테스트 5개"],
                          "decisions": ["토큰 만료 1시간, 갱신 토큰은 발표 뒤로 미룸 — 이유: 시연 범위 밖"],
                          "headsUp": ["다른 API는 Authorization: Bearer 토큰으로 사용자 id를 받아요"], "remaining": []})
    api.call("PATCH", f"/api/cards/{c1['id']}/status", tk, {"status": "DONE"})
    s.ai_session(jung, c6, s.day(2, "11:00"), [f"{J}/payment/PaymentController.java", f"{J}/payment/TossClient.java"],
                 tests=[("./gradlew test --tests *Payment*", "passed")],
                 summary={"headline": "토스 테스트 결제 요청을 붙였어요", "status": "in_progress",
                          "done": ["결제 요청 API", "토스 클라이언트(테스트 키)"],
                          "decisions": ["결제 금액은 서버에서 다시 계산 — 이유: 화면 값은 믿지 않기"],
                          "headsUp": ["토스 테스트 키는 팀 노션에 있어요(저장소에 넣지 않았어요)"],
                          "remaining": ["승인 콜백", "환불"]})
    s.ai_session(park, c3, s.day(2, "13:30"),
                 ["src/main/resources/db/migration/V2__reservations.sql", f"{J}/search/ReservationQueryRepository.java"],
                 tests=[("./gradlew test --tests *ReservationQuery*", "passed")],
                 arch={"result": "passed", "summary": "계층 규칙 통과", "durationMs": 8300},
                 # 검색 조각은 검색어 낱말이 처음 든 칸에서 나온다. '결정과 이유'가 보이게 앞 칸(한 줄 요약·한 일)에는 '예약'·'중복'을 쓰지 않는다.
                 summary={"headline": "DB 표를 만들고 목록 조회 쿼리를 붙였어요", "status": "in_progress",
                          "done": ["reservations 표 마이그레이션(V2)", "방·날짜로 목록 조회 쿼리", "목록 조회 테스트 3개"],
                          "decisions": ["같은 방·같은 시간 중복 예약은 DB 유니크 제약(room_id, start_at)으로 막기로 — "
                                        "이유: 동시 요청 두 개가 서비스 검사를 함께 통과할 수 있어서"],
                          "headsUp": ["예약 API에서 유니크 제약 오류(DataIntegrityViolationException)를 409로 바꿔 줘야 해요"],
                          "remaining": ["날짜·인원 조건 검색", "목록 화면 연결"]})
    s.ai_session(lee, c4, s.day(2, "15:00"),
                 [f"{J}/notification/MailSender.java", f"{J}/notification/ReservationMailTemplate.java"],
                 tests=[("./gradlew test --tests *Mail*", "passed")],
                 summary={"headline": "예약 확정·취소 메일을 보내게 했어요", "status": "in_progress",
                          "done": ["확정·취소 메일 템플릿", "메일 보내기(로컬은 MailHog)"],
                          "decisions": ["메일은 예약 저장 트랜잭션이 끝난 뒤 보내기 — 이유: 롤백된 예약에 메일이 가지 않게"],
                          "headsUp": [], "remaining": ["보내기 실패 시 다시 보내기"]})
    s.commit(choi, s.day(2, "16:30"), "[#5] 관리자 화면 뼈대: 방 목록과 전체 예약 표",
             [f"{W}/admin/AdminPage.tsx", f"{W}/admin/AdminReservationTable.tsx"], "card-5-admin")
    s.ai_session(jung, c6, s.day(2, "17:30"), [f"{J}/payment/PaymentCallbackController.java", f"{J}/payment/Payment.java"],
                 tests=[("./gradlew test --tests *Payment*", "failed")],
                 summary={"headline": "결제 승인 콜백을 받는 중인데 환불은 못 끝냈어요", "status": "in_progress",
                          "done": ["승인 콜백 받기", "payments 표"],
                          "decisions": [],
                          "headsUp": ["콜백 서명 검사 테스트가 실패해요(테스트 키로는 서명이 비어 있음)"],
                          "remaining": ["결제 실패 시 예약 되돌리기", "환불"]})
    s.ai_session(kim, c2, s.day(2, "20:00"),
                 [f"{J}/reservation/ReservationController.java", RESERVATION_SERVICE, RESERVATION_ENTITY],
                 tests=[("./gradlew test --tests *Reservation*", "passed")],
                 arch={"result": "passed", "summary": "계층 규칙 통과", "durationMs": 8100},
                 summary={"headline": "예약 만들기 API를 붙였어요", "status": "in_progress",
                          "done": ["POST /reservations", "예약 엔티티와 저장", "만들기 테스트 4개"],
                          "decisions": ["예약 단위는 30분 칸 — 이유: 방 사용 규칙이 30분 단위"],
                          "headsUp": [], "remaining": ["취소 API", "유니크 제약 오류 처리"]})

    # ── 어제 ──
    s.ai_session(park, c3, s.day(1, "10:00"),
                 [f"{J}/search/ReservationSearchController.java", f"{J}/search/ReservationSearchService.java"],
                 tests=[("./gradlew test --tests *Search*", "failed"), ("./gradlew test --tests *Search*", "passed")],
                 rules=rule_file(STANDARDS_V2),
                 arch={"result": "passed", "summary": "계층 규칙 통과", "durationMs": 8000},
                 summary={"headline": "빈 방 찾기 검색 API를 만들었어요", "status": "in_progress",
                          "done": ["GET /rooms/available?date=&people=", "검색 테스트 4개"],
                          "decisions": ["시간은 Asia/Seoul로 받기로 하고 공용 규칙에 한 줄 더함 — 이유: 자정 근처 예약이 하루씩 밀렸어요"],
                          "headsUp": ["공용 규칙 파일에 시간대 규칙을 더했어요. 승인 부탁해요"],
                          "remaining": ["목록 화면 연결", "취소 버튼 노출 시간"]})
    s.ai_session(lee, c4, s.day(1, "11:30"),
                 [f"{J}/notification/RetryScheduler.java", f"{J}/notification/MailSender.java"],
                 tests=[("./gradlew test --tests *Retry*", "failed")],
                 summary={"headline": "알림 재시도를 시작했어요. 남은 일 2개", "status": "in_progress",
                          "done": ["실패한 메일을 notification_outbox 표에 쌓기", "재시도 스케줄러 뼈대"],
                          "decisions": ["재시도는 DB 표(outbox)로 — 이유: 서버를 다시 켜도 잃지 않게"],
                          "headsUp": ["재시도 테스트 하나가 실패해요: 시계를 주입해야 해요"],
                          "remaining": ["실패한 메일을 1·5·15분 간격으로 다시 보내기", "3번 실패하면 관리자 화면에 '알림 실패' 표시"]})
    s.commit(choi, s.day(1, "14:00"), "[#5] 예약 표에 상태 거르기와 강제 취소 버튼",
             [f"{W}/admin/AdminReservationTable.tsx", f"{J}/admin/AdminReservationController.java"], "card-5-admin")
    s.ai_session(kim, c2, s.day(1, "16:00"),
                 [f"{J}/reservation/ReservationController.java", RESERVATION_SERVICE],
                 tests=[("./gradlew test --tests *Reservation*", "passed")],
                 arch={"result": "passed", "summary": "계층 규칙 통과", "durationMs": 7700},
                 summary={"headline": "예약 취소 API를 붙였어요", "status": "in_progress",
                          "done": ["DELETE /reservations/{id}", "본인 예약만 취소", "취소 테스트 3개"],
                          "decisions": ["취소는 시작 30분 전까지만 — 이유: 노쇼로 방이 비는 걸 줄이려고"],
                          "headsUp": ["취소되면 알림 메일이 나가요(#4)"], "remaining": ["유니크 제약 오류를 409로", "관리자 취소"]})

    # 공용 규칙 v2(박서연)는 최하린이 승인해 두었다. v3 승인 대기는 시연 중 live.py rule로 넣는다.
    rules = api.call("GET", f"/api/teams/{tid}/rules", tk)
    for p_ in rules.get("pending", []):
        if p_.get("status") == "PENDING":
            api.call("POST", f"/api/teams/{tid}/rules/versions/{p_['versionId']}/approve", choi["key"])

    # ── 오늘 ──
    review_at = s.ago(130)
    api.call("POST", "/v1/reviews", integration["key"], {
        "prNumber": 7, "prUrl": "https://github.com/example-capstone/studyroom/pull/7", "branch": "card-2-reservation-api",
        "reviewId": random.randint(10**9, 2 * 10**9), "author": "seoyeon-park", "authorType": "User",
        "state": "CHANGES_REQUESTED", "body": None, "submittedAt": d.iso(review_at),
        "comments": [
            {"id": random.randint(10**9, 2 * 10**9), "path": RESERVATION_SERVICE, "line": 58,
             "body": "저장 전에 같은 방·같은 시간이 비었는지 먼저 확인해 주세요. 지금은 유니크 제약 오류가 500으로 나가요 → 409 '이미 예약된 시간이에요'로.",
             "createdAt": d.iso(review_at)},
            {"id": random.randint(10**9, 2 * 10**9), "path": "src/test/java/com/studyroom/reservation/ReservationServiceTest.java",
             "line": 1, "body": "동시 요청 테스트가 없어요. 같은 방·같은 시간 요청 2개를 동시에 보내서 하나만 성공하는지 확인해 주세요.",
             "createdAt": d.iso(review_at)},
        ]})
    kim_open = s.ai_session(kim, c2, s.ago(95), [RESERVATION_SERVICE, RESERVATION_ENTITY,
                                                  f"{J}/reservation/ReservationController.java", RESERVATION_SERVICE],
                            tests=[("./gradlew test --tests *Reservation*", "failed")], close=False, step=18)
    park_open = s.ai_session(park, c3, s.ago(70), [f"{J}/search/ReservationSearchService.java",
                                                   f"{W}/reservations/ReservationListPage.tsx"],
                             close=False, step=25)

    # 카드 대화
    s.comment(c6, jung, "결제 취소(환불)는 아직이에요. 콜백 서명 검사는 운영 키로만 돼서 테스트에서는 건너뛰어야 할 것 같아요.")
    s.comment(c2, choi, "회의에서 정한 대로 관리자 강제 취소는 30분 제한 없이 되게 하고, 취소 사유는 꼭 남겨요. "
                        "ReservationService에 adminCancel 하나만 더할게요.")
    s.comment(c3, park, "@김예준 예약 취소 시간 제한 30분 맞나요? 목록에서 '취소' 버튼을 언제까지 보여 줄지 정하려고요.")

    # 정민호가 팀을 나가고(맡은 카드는 담당 없음이 된다) 결제 연동은 이도윤이 이어받는다.
    api.call("DELETE", f"/api/teams/{tid}/members/{jung['id']}", tk)
    api.call("PATCH", f"/api/cards/{c6['id']}/assignee", kim["key"], {"assigneeId": lee["id"]})
    # 이도윤은 알림 재시도를 김예준에게 넘긴다(인수인계).
    api.call("PATCH", f"/api/cards/{c4['id']}/assignee", lee["key"], {"assigneeId": kim["id"]})
    s.comment(c4, lee, "결제 연동을 이어받느라 알림 재시도는 예준 님께 넘겨요. 남은 일은 제 마지막 세션 요약에 있어요.")

    # 데이터 카드: 원문 보존 기간 90일
    api.call("PUT", f"/api/teams/{tid}/data-policy", tk, {"promptRetentionDays": 90})

    # 최하린: IntelliJ에서 저장 전 편집(5분 동안만 보인다 — 시연 중에는 live.py keep이 1분마다 다시 보낸다)
    s.ide_editing(choi, [RESERVATION_SERVICE, f"{W}/admin/AdminReservationTable.tsx"])

    entry["cards"] = {str(c["number"]): c["id"] for c in (c1, c2, c3, c4, c5, c6, c7)}
    entry["sessions"] = {"kimOpen": kim_open, "parkOpen": park_open}
    entry["standardsV2"] = STANDARDS_V2
    d.save(server, entry)

    print(f"시연 팀 '{team['name']}'을 {server}에 만들었어요. 팀원 5명(1명 나감), 카드 7장.")
    print(f"키 파일: {d.KEY_FILE} (권한 600)")
    print("  웹 로그인: members.김예준.key(장면 1~8), teamKey(장면 9 설정)")
    print(f"시연 전: python3 demo/live.py keep --server {server}   # 최하린의 IntelliJ 편집이 5분마다 사라지지 않게")


if __name__ == "__main__":
    main()
