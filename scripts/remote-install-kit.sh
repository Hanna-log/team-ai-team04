#!/usr/bin/env bash
# 팀장용 원격 한 줄 설치 스크립트:
#   curl -fsSL https://<서버주소>/downloads/install-kit.sh | bash -s -- --server https://<서버주소> [대상_경로]
# - 자료실에서 teamai-kit.tar.gz와 .sha256을 받아 체크섬을 확인한 뒤,
#   안의 scripts/install-kit.sh <대상_경로>를 실행한다.
# - 기존 파일은 .teamai/backup-<시각>/에 백업하고, 키·설정은 건드리지 않으며, 커밋도 하지 않는다.
set -eu

DEFAULT_SERVER="__TEAMAI_DEFAULT_SERVER__"
if [ "$DEFAULT_SERVER" = "__TEAMAI_DEFAULT_SERVER__" ]; then
  DEFAULT_SERVER=""
fi

usage() {
  cat <<'EOF'
사용법:
  curl -fsSL https://<서버주소>/downloads/install-kit.sh | bash -s -- --server https://<서버주소> [대상_경로]

옵션:
  --server <주소>   team-ai 서버 주소 (또는 TEAMAI_SERVER 환경변수)
  -h, --help        도움말 보기

대상_경로를 생략하면 현재 폴더(.)에 설치해요.
EOF
}

SERVER="${TEAMAI_SERVER:-$DEFAULT_SERVER}"
DEST="."
DEST_SET=0

while [ $# -gt 0 ]; do
  case "$1" in
    --server)
      if [ $# -lt 2 ]; then
        echo "--server 뒤에 서버 주소가 필요해요." >&2
        exit 2
      fi
      SERVER="$2"
      shift 2
      ;;
    --server=*)
      SERVER="${1#--server=}"
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    -*)
      echo "알 수 없는 옵션이에요: $1" >&2
      usage >&2
      exit 2
      ;;
    *)
      if [ "$DEST_SET" = 1 ]; then
        echo "대상 경로는 하나만 적어 주세요: $1" >&2
        exit 2
      fi
      DEST="$1"
      DEST_SET=1
      shift
      ;;
  esac
done

SERVER="${SERVER%/}"
if [ -z "$SERVER" ]; then
  echo "서버 주소가 필요해요. --server https://<서버주소> 또는 TEAMAI_SERVER 환경변수로 알려 주세요." >&2
  exit 2
fi

for cmd in curl tar git; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "필요한 도구가 없어요: $cmd" >&2
    exit 1
  fi
done

if [ ! -d "$DEST" ]; then
  echo "팀 저장소 폴더가 없어요: $DEST" >&2
  exit 2
fi
DEST="$(cd "$DEST" && pwd)"
if ! git -C "$DEST" rev-parse --git-dir >/dev/null 2>&1; then
  echo "git 저장소가 아니에요: $DEST" >&2
  echo "팀 저장소 최상위 폴더로 이동한 뒤 다시 실행해 주세요." >&2
  exit 2
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

KIT_URL="$SERVER/downloads/teamai-kit.tar.gz"
SHA_URL="$SERVER/downloads/teamai-kit.tar.gz.sha256"

echo "team-ai 키트를 내려받는 중이에요: $KIT_URL"
curl -fsSL "$KIT_URL" -o "$TMP/teamai-kit.tar.gz"
curl -fsSL "$SHA_URL" -o "$TMP/teamai-kit.tar.gz.sha256"

(
  cd "$TMP"
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 -c teamai-kit.tar.gz.sha256
  elif command -v sha256sum >/dev/null 2>&1; then
    sha256sum -c teamai-kit.tar.gz.sha256
  else
    echo "체크섬을 확인할 도구(shasum 또는 sha256sum)가 없어요." >&2
    exit 1
  fi
)

mkdir -p "$TMP/kit"
tar -xzf "$TMP/teamai-kit.tar.gz" -C "$TMP/kit"
bash "$TMP/kit/scripts/install-kit.sh" "$DEST"
