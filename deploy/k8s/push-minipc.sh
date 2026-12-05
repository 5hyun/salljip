#!/usr/bin/env bash
# Mac 에서: 커밋(기본 HEAD)을 미니PC bare repo 의 launch 브랜치로 push → 훅이 빌드 → deploy 브랜치 → ArgoCD 롤링 배포.
# 그 커밋에 deploy/k8s 가 없으면(아직 커밋 안 함) 작업 트리의 인프라 파일을 얹은 임시 커밋을 만들어 보낸다.
# 작업 트리·인덱스·현재 브랜치는 건드리지 않는다.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
# 레포에 없는 로컬 설정: MINIPC_TARGET(user@host), MINIPC_KEY(ssh 키 폴더). 예시는 minipc.env.example
[ -f "$HERE/minipc.env" ] && . "$HERE/minipc.env"
: "${MINIPC_TARGET:?deploy/k8s/minipc.env 에 MINIPC_TARGET=user@host 를 넣어 주세요}"
KEY=${MINIPC_KEY:-$HOME/.ssh}
export GIT_SSH_COMMAND="ssh -i $KEY/id_ed25519 -o UserKnownHostsFile=$KEY/known_hosts -o BatchMode=yes"
cd "$(git rev-parse --show-toplevel)"
git remote get-url minipc >/dev/null 2>&1 || git remote add minipc "$MINIPC_TARGET:git/mompyeon.git"
BASE=$(git rev-parse "${1:-HEAD}")
C=$BASE
if ! git cat-file -e "$BASE:deploy/k8s/charts/mompyeon/Chart.yaml" 2>/dev/null; then
  IDX=$(mktemp); trap 'rm -f $IDX' EXIT
  export GIT_INDEX_FILE=$IDX
  git read-tree "$BASE"
  for p in deploy/k8s .github ops docs/ops apps/api/Dockerfile apps/web/Dockerfile; do [ -e "$p" ] && git add -f "$p"; done
  C=$(git commit-tree "$(git write-tree)" -p "$BASE" -m "infra overlay on ${BASE:0:7}")
  unset GIT_INDEX_FILE
  echo "deploy/k8s 가 커밋에 없어 인프라 파일을 얹은 임시 커밋 ${C:0:7} 을 보냅니다."
fi
git push -f minipc "$C:refs/heads/launch"
echo "빌드 로그: ssh $MINIPC_TARGET 'tail -f \$(ls -t ~/git/build-logs/* | head -1)'"
