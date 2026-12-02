#!/usr/bin/env python3
"""시연 중 실시간 장면 명령. 키는 seed.py가 만든 ~/.config/teamai/demo-02.json에서 읽고 찍지 않는다.

  python3 demo/live.py keep        [--server 주소] [--minutes 40]  시연 내내 켜 둔다(최하린 IntelliJ 편집 유지)
  python3 demo/live.py overlap     [--server 주소]   이도윤의 Antigravity 세션이 Reservation.java를 고쳐 새 겹침이 뜬다
  python3 demo/live.py session-end [--server 주소]   그 세션을 끝내고 정해진 칸 요약을 팀 기록에 남긴다
  python3 demo/live.py rule        [--server 주소]   박서연의 Codex 세션이 공용 규칙에 한 줄 더해 승인 대기가 생긴다
  python3 demo/live.py set-agent 최하린 none [--server 주소]  이미 만든 팀의 팀원 에이전트 바꾸기(none = AI 안 씀)
"""
import argparse
import datetime as dt
import hashlib
import random
import sys
import time

import demo_api as d
from demo_api import J, W, RESERVATION_ENTITY, RESERVATION_SERVICE

STANDARDS = ".teamai/standards.md"
RULE_V3_LINE = "- 예약 상태 바꾸기(확정·취소)는 ReservationService 한 곳에서만 한다\n"


def member(entry, name):
    m = dict(entry["members"][name])
    m["name"] = name
    return m


def ev(api, m, event, sid, agent=None, **kw):
    api.event(m["key"], event, sid, d.now(), agent or m["agent"], kitVersion=d.KIT_VERSION, **kw)


def ide_editing(api, m, files):
    api.call("POST", "/v1/events", m["key"], {
        "eventId": f"ide-{d.uuid.uuid4()}", "event": "HumanWork", "agent": "intellij", "sessionId": "ide-editing",
        "occurredAt": d.iso(d.now()), "changedFiles": files, "kitVersion": d.KIT_VERSION})


def keep(api, server, entry, minutes):
    choi = member(entry, "최하린")
    kim, park = member(entry, "김예준"), member(entry, "박서연")
    end = time.time() + minutes * 60
    i = 0
    print(f"{minutes:g}분 동안 1분마다 보내요(Ctrl+C로 멈춤). 최하린 IntelliJ 편집 + 김예준·박서연 AI 세션 움직임.")
    try:
        while time.time() < end:
            ide_editing(api, choi, [RESERVATION_SERVICE, f"{W}/admin/AdminReservationTable.tsx"])
            if i % 4 == 0:
                # 열린 AI 세션이 '몇 분 전'으로 너무 오래돼 보이지 않게 가끔 프롬프트 하나씩.
                ev(api, kim, "UserPromptSubmit", entry["sessions"]["kimOpen"])
                ev(api, park, "UserPromptSubmit", entry["sessions"]["parkOpen"])
            i += 1
            print(f"  {dt.datetime.now().strftime('%H:%M:%S')} 보냄 ({i})", flush=True)
            time.sleep(60)
    except KeyboardInterrupt:
        print("멈췄어요. 5분 뒤 최하린의 IntelliJ 편집 표시가 사라져요.")


def overlap(api, server, entry):
    lee = member(entry, "이도윤")
    sid = f"antigravity-live-{random.getrandbits(32):08x}"
    ev(api, lee, "SessionStart", sid, cardId=entry["cards"]["6"], source="startup")
    ev(api, lee, "UserPromptSubmit", sid)
    ev(api, lee, "PostToolUse", sid, toolName="Edit", filePath=f"{J}/payment/PaymentService.java")
    ev(api, lee, "PostToolUse", sid, toolName="Edit", filePath=RESERVATION_ENTITY)
    ev(api, lee, "Stop", sid, changedFiles=[f"{J}/payment/PaymentService.java", RESERVATION_ENTITY])
    entry.setdefault("sessions", {})["leeLive"] = sid
    d.save(server, entry)
    print("이도윤(Antigravity, #6 결제 연동)이 Reservation.java를 고쳤어요. 김예준의 열린 세션과 겹쳐요.")
    print("홈은 1분마다 새로 읽어요. 바로 보려면 새로 고침하거나 '지금 작업 중'을 열어요.")


def session_end(api, server, entry):
    lee = member(entry, "이도윤")
    sid = entry.get("sessions", {}).get("leeLive")
    if not sid:
        overlap(api, server, entry)
        sid = entry["sessions"]["leeLive"]
        time.sleep(2)
    files = [f"{J}/payment/PaymentService.java", RESERVATION_ENTITY]
    ev(api, lee, "PostToolUse", sid, toolName="Bash", testCommand="./gradlew test --tests *Payment*", testResult="passed")
    ev(api, lee, "Stop", sid, changedFiles=files)
    ev(api, lee, "SessionEnd", sid, reason="exit", changedFiles=files)
    api.call("POST", f"/v1/sessions/{sid}/summary", lee["key"], {"structured": {
        "headline": "결제가 끝나면 예약을 확정 상태로 바꾸게 했어요", "status": "in_progress",
        "done": ["결제 승인 뒤 예약 확정", "결제 테스트 통과"],
        "decisions": ["예약에 paymentStatus 칸을 더함 — 이유: 결제 전 예약을 10분 뒤 자동으로 풀려고"],
        "headsUp": ["김예준 님 카드 범위의 Reservation.java에 paymentStatus 칸을 더했어요"],
        "remaining": ["결제 실패 시 예약 되돌리기", "환불"]}})
    entry["sessions"].pop("leeLive", None)
    d.save(server, entry)
    print("이도윤 세션을 끝내고 요약을 남겼어요. 홈 '팀 기록' 맨 위에 보여요.")


def rule(api, server, entry):
    park = member(entry, "박서연")
    content = entry.get("standardsV2", "") + RULE_V3_LINE
    sid = entry["sessions"]["parkOpen"]
    # 규칙 파일은 ruleFiles로만 보낸다(지금 작업 중 칸의 대표 파일이 규칙 파일로 바뀌지 않게).
    ev(api, park, "UserPromptSubmit", sid)
    ev(api, park, "Stop", sid, changedFiles=[f"{J}/search/ReservationSearchService.java",
                                             f"{W}/reservations/ReservationListPage.tsx"],
       ruleFiles=[{"path": STANDARDS, "hash": hashlib.sha256(content.encode()).hexdigest()[:16],
                   "content": content, "truncated": False}])
    print("박서연의 Codex 세션이 .teamai/standards.md에 한 줄 더했어요. 김예준 홈 '나에게 온 것'에 규칙 승인이 떠요.")


AGENTS = ("claude-code", "codex", "antigravity", "none")


def set_agent(api, server, entry, name, agent):
    """이미 만든 시연 팀 팀원의 에이전트를 팀 키로 바꾼다(none = AI 안 씀). 같은 값이면 서버가 그대로 둔다."""
    if agent not in AGENTS:
        sys.exit(f"에이전트는 {', '.join(AGENTS)} 중 하나예요(none = AI 안 씀).")
    m = entry["members"].get(name)
    if not m:
        sys.exit(f"시연 팀에 '{name}' 팀원이 없어요. 있는 팀원: {', '.join(entry['members'])}")
    updated = api.call("PUT", f"/api/teams/{entry['teamId']}/members/{m['id']}/agent", entry["teamKey"],
                       {"agent": agent})
    m["agent"] = updated["agent"]
    d.save(server, entry)
    label = "AI 안 씀" if agent == "none" else agent
    print(f"{name}의 에이전트를 바꿨어요: {label}. 팀원 목록·담당자·홈에 바로 보여요(새로 고침).")


def main():
    p = argparse.ArgumentParser(description="시연 중 실시간 장면")
    p.add_argument("command", choices=["keep", "overlap", "session-end", "rule", "set-agent"])
    p.add_argument("target", nargs="*", help="set-agent 이름 에이전트 (예: set-agent 최하린 none)")
    p.add_argument("--server", default=d.DEFAULT_SERVER)
    p.add_argument("--minutes", type=float, default=40, help="keep을 몇 분 돌릴지(기본 40)")
    args = p.parse_args()
    if (args.command == "set-agent") != bool(args.target) or (args.target and len(args.target) != 2):
        p.error("set-agent에만 '이름 에이전트' 두 개를 붙여요. 예: live.py set-agent 최하린 none")
    server = args.server.rstrip("/")
    api = d.Api(server)
    entry = d.load(server)
    if args.command == "set-agent":
        set_agent(api, server, entry, *args.target)
    elif args.command == "keep":
        keep(api, server, entry, args.minutes)
    elif args.command == "overlap":
        overlap(api, server, entry)
    elif args.command == "session-end":
        session_end(api, server, entry)
    else:
        rule(api, server, entry)


if __name__ == "__main__":
    sys.exit(main())
