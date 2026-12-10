#!/usr/bin/env python3
"""Stop 훅: 이 세션에서 Java 파일이 바뀌었으면 아키텍처 검사를 돌리고, 실패하면 멈춤을 막아 AI가 고치게 한다.

사용: python3 .teamai/hooks/arch_stop.py [저장소]   (훅 입력 JSON은 stdin)
- 바뀐 파일에 .java가 있고, 저장소에 생성된 검사 테스트(arch_check.py가 만든 것)가 있을 때만 돈다.
- 마지막 검사 뒤 Java 파일이 그대로면(바뀐 파일 해시가 같으면) 다시 돌리지 않는다.
- 검사 명령은 공용 규칙 아키텍처 칸의 checkCommand, 없으면 검사 테스트만 도는 gradle 명령.
- 제한 시간(checkTimeout, 기본 180초)을 넘기면 '시간 초과'로 기록하고 막지 않는다.
- 실패하면 decision: block으로 이유(어긴 규칙·파일)를 돌려준다. 한 세션에서 막는 것은 MAX_BLOCKS번까지.
- 결과는 send.sh ArchCheck로 보낸다(서버가 꺼져 있으면 아웃박스에 쌓인다).
- 끄기: 환경 변수 TEAMAI_ARCH_CHECK=0 또는 .teamai/local.json의 "archCheck": false.
"""
import hashlib
import json
import os
import re
import signal
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import arch_check  # noqa: E402
import lib  # noqa: E402

MAX_BLOCKS = 2
DEFAULT_TIMEOUT_SEC = 180
TEST_NAMES = ("LayeredArchitectureTest.java", "ModuleArchitectureTest.java")
SKIP_DIRS = {".git", "node_modules", "build", ".gradle", "dist", "out", "target", ".idea", ".teamai"}
FILE_RE = re.compile(r"\(([A-Za-z0-9_$]+\.java)(?::\d+)?\)|\b([A-Za-z0-9_]+\.java)\b")
RULE_RE = re.compile(r"Rule '(.+?)' was violated")
MODULITH_RE = re.compile(r"(Module '[^']+' depends on .+|Cycle detected: .+)")
NPLUSONE_RE = re.compile(r"N\+1 의심: 쿼리 \d+번\(상한 \d+번\)(?: — [A-Za-z0-9_$.()]+)?")
NPLUSONE_KIND = "n-plus-one"


def query_count_failures(output, project_dir=None):
    """출력과 JUnit 결과 XML(build/test-results)에서 'N+1 의심: 쿼리 N번(상한 M번)' 메시지를 뽑는다.
    gradle 기본 출력에는 실패 메시지가 안 나올 수 있어 XML도 본다."""
    texts = [output]
    results = os.path.join(project_dir, "build", "test-results") if project_dir else None
    if results and os.path.isdir(results):
        for dirpath, _, filenames in os.walk(results):
            for name in sorted(filenames):
                if name.startswith("TEST-") and name.endswith(".xml"):
                    try:
                        with open(os.path.join(dirpath, name), encoding="utf-8", errors="replace") as f:
                            texts.append(f.read())
                    except OSError:
                        pass
    found = []
    for text in texts:
        for m in NPLUSONE_RE.finditer(text):
            if m.group(0) not in found:
                found.append(m.group(0))
    return found[:5]


def state_path(root, session_id):
    digest = hashlib.sha256(session_id.encode("utf-8")).hexdigest()[:32]
    return os.path.join(root, ".teamai", "arch-state", f"{digest}.json")


def disabled(root):
    if os.environ.get("TEAMAI_ARCH_CHECK") == "0" or os.environ.get("TEAMAI_SUMMARY") == "1":
        return True
    cfg = lib._read_json(os.path.join(root, ".teamai", "local.json"), {})
    return isinstance(cfg, dict) and cfg.get("archCheck") is False


def read_config(root):
    try:
        with open(os.path.join(root, ".teamai", "standards.md"), encoding="utf-8") as f:
            return arch_check.read_config(f.read())
    except (OSError, arch_check.ArchConfigError):
        return None


def find_check_test(root):
    """생성된 검사 테스트를 찾아 (gradle 프로젝트 폴더, 테스트 파일)을 돌려준다. 없으면 None."""
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for name in TEST_NAMES:
            if name in filenames and os.path.basename(dirpath) == "architecture":
                full = os.path.join(dirpath, name)
                rel = os.path.relpath(full, root).replace(os.sep, "/")
                marker = "/src/test/java/"
                if ("/" + rel).find(marker) < 0:
                    continue
                project = ("/" + rel).split(marker, 1)[0].lstrip("/")
                return os.path.join(root, project) if project else root, full
    return None


def check_command(config, root, project_dir):
    """(명령, 실행 폴더). 칸에 checkCommand가 있으면 저장소 맨 위에서 그대로, 없으면 검사 테스트만 도는 gradle."""
    if config and config.get("checkCommand"):
        return config["checkCommand"], root
    base = config["basePackage"] if config else "*"
    tests = f"--tests '{base}.architecture.*'"
    if os.path.isfile(os.path.join(project_dir, "gradlew")):
        return f"./gradlew test {tests}", project_dir
    rel = os.path.relpath(project_dir, root)
    return (f"./gradlew -p {rel} test {tests}" if rel != "." else f"./gradlew test {tests}"), root


def timeout_sec(config):
    raw = os.environ.get("TEAMAI_ARCH_TIMEOUT") or (config or {}).get("checkTimeout")
    try:
        value = int(raw)
        return value if value > 0 else DEFAULT_TIMEOUT_SEC
    except (TypeError, ValueError):
        return DEFAULT_TIMEOUT_SEC


def run_check(command, cwd, limit):
    """(결과, 출력, 걸린 밀리초). 제한 시간을 넘기면 프로세스 묶음을 끊고 timeout."""
    started = time.monotonic()
    proc = subprocess.Popen(command, shell=True, cwd=cwd, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, start_new_session=True)
    try:
        out, _ = proc.communicate(timeout=limit)
        result = "passed" if proc.returncode == 0 else "failed"
    except subprocess.TimeoutExpired:
        try:
            os.killpg(proc.pid, signal.SIGKILL)
        except OSError:
            pass
        out, _ = proc.communicate()
        result = "timeout"
    elapsed = int((time.monotonic() - started) * 1000)
    return result, (out or b"").decode("utf-8", errors="replace"), elapsed


def violations(output):
    """출력에서 어긴 규칙과 파일을 짧게 뽑는다."""
    rules, files = [], []
    for line in output.splitlines():
        for m in RULE_RE.finditer(line):
            if m.group(1) not in rules:
                rules.append(m.group(1))
        m = MODULITH_RE.search(line)
        if m and m.group(1).strip() not in rules:
            rules.append(m.group(1).strip())
        if "Test.java" in line and "architecture" in line.lower():
            continue
        for m in FILE_RE.finditer(line):
            name = m.group(1) or m.group(2)
            if name and not name.endswith("ArchitectureTest.java") and name not in files:
                files.append(name)
    return rules[:5], files[:10]


def summarize(result, output, limit, queries=None):
    if result == "passed":
        return None
    if result == "timeout":
        return f"검사가 {limit}초 안에 끝나지 않았어요."
    rules, files = violations(output)
    parts = list(queries or [])
    if rules:
        parts.append("어긴 규칙: " + " / ".join(r[:200] for r in rules))
    if files:
        parts.append("파일: " + ", ".join(files))
    if not parts:
        tail = [ln.strip() for ln in output.splitlines() if ln.strip()][-3:]
        parts.append("검사 실패: " + " | ".join(tail)[:300] if tail else "검사 실패")
    return lib.mask("; ".join(parts))[:500]


def send_result(root, session_id, result, summary, elapsed, kind=None):
    send = os.path.join(HERE, "send.sh")
    if not os.path.isfile(send):
        return
    check = {"result": result, "summary": summary, "durationMs": elapsed}
    if kind:
        check["kind"] = kind
    body = {"session_id": session_id, "hook_event_name": "ArchCheck", "arch_check": check}
    env = dict(os.environ, CLAUDE_PROJECT_DIR=root)
    try:
        subprocess.run(["bash", send, "ArchCheck"], input=json.dumps(body).encode("utf-8"), env=env,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
    except Exception:
        pass


def java_hash(root, java_files):
    h = hashlib.sha256()
    for rel in sorted(java_files):
        h.update(rel.encode("utf-8") + b"\0" + lib.file_fingerprint(os.path.join(root, rel)).encode() + b"\n")
    return h.hexdigest()


def block_reason(summary, blocks):
    return (f"[team-ai 아키텍처 검사 실패 {blocks}/{MAX_BLOCKS}] {summary}\n"
            "공용 규칙(.teamai/standards.md)의 구조를 지키도록 위 파일을 고친 뒤 멈추세요. 멈출 때 검사를 다시 돌려요.")


def handle(data, root):
    """훅 응답(dict 또는 None)을 돌려준다."""
    if not isinstance(data, dict) or disabled(root):
        return None
    agy = lib.is_antigravity(data)
    if agy:
        data = lib.from_antigravity(data)
    session_id = lib.single_line(data.get("session_id"))
    if not session_id:
        return None
    changed = lib.compute_git_changed_files(root, session_id, cleanup=False)
    java_files = [f for f in changed or [] if f.endswith(".java")]
    if not java_files:
        return None
    found = find_check_test(root)
    if not found:
        return None
    project_dir, _ = found
    current = java_hash(root, java_files)
    spath = state_path(root, session_id)
    state = lib._read_json(spath, {})
    if not isinstance(state, dict):
        state = {}
    if state.get("hash") == current:
        return None  # 마지막 검사 뒤 Java 파일이 그대로다.
    config = read_config(root)
    command, cwd = check_command(config, root, project_dir)
    limit = timeout_sec(config)
    result, output, elapsed = run_check(command, cwd, limit)
    queries = query_count_failures(output, project_dir) if result == "failed" else []
    kind = NPLUSONE_KIND if queries else None
    summary = summarize(result, output, limit, queries)
    blocks = state.get("blocks") if isinstance(state.get("blocks"), int) else 0
    should_block = result == "failed" and blocks < MAX_BLOCKS
    state.update({"hash": current, "result": result, "blocks": blocks + (1 if should_block else 0)})
    try:
        lib._write_json_atomic(spath, state)
    except Exception:
        pass
    send_result(root, session_id, result, summary, elapsed, kind)
    if should_block:
        # Antigravity Stop은 decision "continue"로 이유를 AI에게 돌려주고 이어서 하게 한다(ADR 0010).
        return {"decision": "continue" if agy else "block", "reason": block_reason(summary, blocks + 1)}
    if agy:
        # Antigravity Stop 출력에는 화면 알림 칸이 없다 → 실패(막기를 다 씀)·시간 초과는 다음 질문 때 띄운다. 결과는 서버에 기록됐다.
        if result == "failed":
            lib.agy_notice_add(root, f"[team-ai 아키텍처 검사] 실패로 기록했어요(막기 {MAX_BLOCKS}번을 다 썼어요). {summary}")
        elif result == "timeout":
            lib.agy_notice_add(root, f"[team-ai 아키텍처 검사] 시간 초과로 기록했어요. {summary}")
        return None
    if result == "failed":
        return {"systemMessage": f"[team-ai 아키텍처 검사] 실패로 기록했어요(막기 {MAX_BLOCKS}번을 다 썼어요). {summary}"}
    if result == "timeout":
        return {"systemMessage": f"[team-ai 아키텍처 검사] 시간 초과로 기록했어요. {summary}"}
    return None


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    root = os.path.realpath(argv[0] if argv else os.environ.get("CLAUDE_PROJECT_DIR") or os.path.join(HERE, "..", ".."))
    try:
        data = json.loads(sys.stdin.read() or "{}")
    except ValueError:
        return 0
    try:
        out = handle(data, root)
    except Exception:
        return 0  # 검사기가 망가져도 세션을 막지 않는다.
    if out:
        print(json.dumps(out, ensure_ascii=False, separators=(",", ":")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
