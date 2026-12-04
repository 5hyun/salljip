#!/usr/bin/env bash
# 최초 1회 부트스트랩(미니PC에서). 이후 배포는 push → 훅 → ArgoCD 로만 한다.
set -euo pipefail
export PATH=$HOME/bin:$PATH
HERE=$(cd "$(dirname "$0")" && pwd)
K8S=$HERE/..
# 1) bare repo + 훅
mkdir -p $HOME/git/bin $HOME/git/build-logs
[ -d $HOME/git/mompyeon.git ] || git init -q --bare -b launch $HOME/git/mompyeon.git
install -m 755 $HERE/build-deploy.sh $HOME/git/bin/build-deploy.sh
install -m 755 $HERE/post-receive $HOME/git/mompyeon.git/hooks/post-receive
# 2) 클러스터 안 git 서버
kubectl apply -f $K8S/gitops/gitd.yaml
# 3) Secret
bash $HERE/secrets.sh
# 4) ArgoCD
helm repo add argo https://argoproj.github.io/argo-helm >/dev/null 2>&1 || true
helm repo update argo >/dev/null
helm upgrade --install argocd argo/argo-cd -n argocd --create-namespace --version 7.7.11 -f $K8S/argocd/values.yaml --wait --timeout 10m
kubectl apply -f $K8S/argocd/application.yaml
echo done
