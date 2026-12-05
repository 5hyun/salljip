#!/usr/bin/env bash
# post-receive 훅이 부른다: launch 브랜치 커밋을 빌드 → 로컬 레지스트리 push → deploy 브랜치에 태그 커밋.
# ArgoCD 가 deploy 브랜치를 보고 롤링 배포한다. 동시에 하나만 돈다(flock).
set -euo pipefail
unset GIT_DIR GIT_WORK_TREE GIT_QUARANTINE_PATH GIT_OBJECT_DIRECTORY GIT_ALTERNATE_OBJECT_DIRECTORIES
SHA=$1
REPO=$HOME/git/mompyeon.git
WORK=$HOME/git/work
LOG=$HOME/git/build-logs
REG=localhost:5050
# 서버 전용 설정(레포에 없음): PUBLIC_SITE_URL 등
[ -f "$HOME/k3d-secrets/build.env" ] && . "$HOME/k3d-secrets/build.env"
TAG=${SHA:0:7}
exec 9>$HOME/git/.build.lock
flock 9
echo "== $(date -Is) build $TAG"
[ -d $WORK/.git ] || git clone -q $REPO $WORK
cd $WORK
git fetch -q origin '+refs/heads/*:refs/remotes/origin/*'
git checkout -q -f "$SHA"
NAVER=$(grep -E '^NEXT_PUBLIC_NAVER_MAP_CLIENT_ID=' $HOME/apps/salljip/.env 2>/dev/null | cut -d= -f2- || true)
t0=$(date +%s)
docker build -q -t $REG/mompyeon-api:$TAG apps/api
docker build -q -t $REG/mompyeon-web:$TAG \
  --build-arg NEXT_PUBLIC_API_BASE_URL= \
  --build-arg API_INTERNAL_URL=http://mompyeon-api:8080 \
  --build-arg NEXT_PUBLIC_MAP_PROVIDER=naver \
  --build-arg NEXT_PUBLIC_SITE_URL="${PUBLIC_SITE_URL:-}" \
  --build-arg NEXT_PUBLIC_NAVER_MAP_CLIENT_ID="$NAVER" apps/web
docker push -q $REG/mompyeon-api:$TAG
docker push -q $REG/mompyeon-web:$TAG
echo "build+push ${TAG}: $(( $(date +%s) - t0 ))s"
git checkout -q -B deploy "$SHA"
sed -i -E "s/api: \{ tag: [^ ]+ \}/api: { tag: $TAG }/; s/web: \{ tag: [^ ]+ \}/web: { tag: $TAG }/" deploy/k8s/values-minipc.yaml
git -c user.name=build-bot -c user.email=build-bot@localhost commit -q -am "deploy: $TAG"
git push -q -f origin deploy
echo "deploy branch -> $TAG ($(git rev-parse --short HEAD))"
docker image prune -f --filter "until=72h" >/dev/null 2>&1 || true
