#!/usr/bin/env bash
# 템플릿 YAML 시험: bash templates/github/tests/test_yaml_valid.sh
# templates/github/*.yml을 YAML 파서(ruby -ryaml, 없으면 python yaml)로 읽고 name·on·jobs와 각 job의 runs-on·steps가 있는지 본다.
# actionlint가 있으면 그것도 돌린다.
set -u
DIR="$(cd "$(dirname "$0")/.." && pwd)"
fail=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; fail=1; fi; }

parse() {
  if command -v ruby >/dev/null 2>&1; then
    ruby -ryaml -e '
      d = YAML.safe_load(File.read(ARGV[0]), permitted_classes: [], aliases: false)
      raise "not a map" unless d.is_a?(Hash)
      on = d.key?("on") ? d["on"] : d[true]   # YAML 1.1은 on을 true로 읽는다
      raise "no name" unless d["name"].is_a?(String)
      raise "no on" if on.nil?
      jobs = d["jobs"]
      raise "no jobs" unless jobs.is_a?(Hash) && !jobs.empty?
      jobs.each { |k, j| raise "job #{k}: runs-on/steps" unless j["runs-on"] && j["steps"].is_a?(Array) && !j["steps"].empty? }
      d["jobs"].each_value { |j| j["steps"].each { |s| raise "step without run/uses" unless s["run"] || s["uses"] } }
    ' "$1"
  elif python3 -c 'import yaml' 2>/dev/null; then
    python3 -c '
import sys, yaml
d = yaml.safe_load(open(sys.argv[1], encoding="utf-8"))
on = d.get("on", d.get(True))
assert isinstance(d.get("name"), str) and on is not None and d.get("jobs")
for j in d["jobs"].values():
    assert j.get("runs-on") and j.get("steps")
' "$1"
  else
    echo "YAML 파서(ruby 또는 python yaml)가 없어요" >&2
    return 1
  fi
}

found=0
for f in "$DIR"/*.yml; do
  found=1
  name="${f#"$DIR"/}"
  check "$name: YAML로 읽히고 name·on·jobs·runs-on·steps 있음" "$(parse "$f" 2>&1 >/dev/null | head -3 | sed 's/^/     /' >&2; parse "$f" >/dev/null 2>&1 && echo 1)"
done
check "검사할 .yml이 있음" "$found"

if command -v actionlint >/dev/null 2>&1; then
  check "actionlint" "$(actionlint "$DIR"/*.yml >&2 && echo 1)"
else
  echo "skip actionlint(설치 안 됨)"
fi
exit $fail
