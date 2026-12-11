"""seed.py와 live.py가 함께 쓰는 작은 도구: 공개 API 부르기, 이벤트 보내기, 키 파일 읽고 쓰기.

키는 ~/.config/teamai/demo-02.json(권한 600)에만 둔다. 화면·로그에 키를 찍지 않는다.
키 파일은 서버 주소별로 칸을 나눠서, 로컬에서 시험한 팀과 운영 팀이 서로 덮어쓰지 않는다.
"""
import datetime as dt
import json
import os
import time
import urllib.error
import urllib.request
import uuid

TEAM_NAME = "캡스톤 · 스터디룸 예약 (시연)"
KEY_FILE = os.path.expanduser("~/.config/teamai/demo-02.json")
DEFAULT_SERVER = "http://localhost:8080"
KIT_VERSION = "2026.12.11.1"

# 저장소 안 경로(겹침·검색에 그대로 보인다)
J = "src/main/java/com/studyroom"
W = "frontend/src/pages"
RESERVATION_SERVICE = f"{J}/reservation/ReservationService.java"
RESERVATION_ENTITY = f"{J}/reservation/Reservation.java"


class ApiError(SystemExit):
    pass


class Api:
    def __init__(self, server):
        self.server = server.rstrip("/")

    def call(self, method, path, key=None, body=None, ok_404=False):
        data = json.dumps(body, ensure_ascii=False).encode() if body is not None else None
        req = urllib.request.Request(self.server + path, data=data, method=method)
        if key:
            req.add_header("Authorization", "Bearer " + key)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        for attempt in range(4):
            try:
                with urllib.request.urlopen(req, timeout=20) as res:
                    txt = res.read().decode()
                    return json.loads(txt) if txt.strip() else None
            except urllib.error.HTTPError as e:
                if e.code == 429 and attempt < 3:
                    time.sleep(int(e.headers.get("Retry-After", "5") or 5))
                    continue
                if ok_404 and e.code in (401, 403, 404):
                    return {"_status": e.code}
                # 응답 본문에는 키가 없지만, 혹시 몰라 앞부분만 보인다.
                detail = e.read()[:300].decode("utf-8", "replace")
                raise ApiError(f"{method} {path} -> {e.code} {detail}")
            except urllib.error.URLError as e:
                raise ApiError(f"서버에 닿지 않아요: {self.server} ({e.reason})")
        return None

    def event(self, key, event, session_id, when, agent=None, **fields):
        body = {"eventId": str(uuid.uuid4()), "event": event, "sessionId": session_id, "occurredAt": iso(when)}
        if agent:
            body["agent"] = agent
        body.update({k: v for k, v in fields.items() if v is not None})
        self.call("POST", "/v1/events", key, body)


def iso(when):
    return when.astimezone(dt.timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def now():
    return dt.datetime.now(dt.timezone.utc)


def load_all():
    if not os.path.exists(KEY_FILE):
        return {"servers": {}}
    with open(KEY_FILE, encoding="utf-8") as f:
        data = json.load(f)
    return data if isinstance(data, dict) and "servers" in data else {"servers": {}}


def load(server):
    entry = load_all()["servers"].get(server.rstrip("/"))
    if not entry:
        raise SystemExit(f"{KEY_FILE}에 {server} 시연 팀이 없어요. 먼저 seed.py --server {server} 를 돌려요.")
    return entry


def save(server, entry):
    data = load_all()
    data["servers"][server.rstrip("/")] = entry
    os.makedirs(os.path.dirname(KEY_FILE), exist_ok=True)
    tmp = KEY_FILE + ".tmp"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
    os.chmod(tmp, 0o600)
    os.replace(tmp, KEY_FILE)
