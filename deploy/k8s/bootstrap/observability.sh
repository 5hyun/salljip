#!/usr/bin/env bash
# 관측 스택 설치(최초 1회 부트스트랩). Grafana 관리자 비밀번호는 Secret 에만 둔다.
set -euo pipefail
export PATH=$HOME/bin:$PATH
D=$(cd "$(dirname "$0")/../observability" && pwd)
NS=observability
kubectl get ns $NS >/dev/null 2>&1 || kubectl create ns $NS
kubectl -n $NS get secret grafana-admin >/dev/null 2>&1 || kubectl -n $NS create secret generic grafana-admin --from-literal=admin-user=admin --from-literal=admin-password="$(head -c 24 /dev/urandom | base64 | tr -d '/+=')" >/dev/null
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts >/dev/null 2>&1 || true
helm repo add grafana https://grafana.github.io/helm-charts >/dev/null 2>&1 || true
helm repo update >/dev/null
kubectl apply -f $D/dashboards.yaml
helm upgrade --install prometheus prometheus-community/prometheus -n $NS --version 25.30.1 -f $D/prometheus.yaml
helm upgrade --install loki grafana/loki -n $NS --version 6.24.0 -f $D/loki.yaml
helm upgrade --install tempo grafana/tempo -n $NS --version 1.14.0 -f $D/tempo.yaml
helm upgrade --install alloy grafana/alloy -n $NS --version 0.10.1 -f $D/alloy.yaml
helm upgrade --install grafana grafana/grafana -n $NS --version 8.8.2 -f $D/grafana.yaml
