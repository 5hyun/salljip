#!/usr/bin/env bash
# 미니PC에서 실행. k8s Secret mompyeon-secrets 를 만든다(이미 있으면 값 유지·빈 칸만 채움).
# 값은 화면에 찍지 않는다. 레포에는 이름만 있다.
set -euo pipefail
export PATH=$HOME/bin:$PATH
NS=mompyeon
OLD_ENV=$HOME/apps/salljip/.env          # 기존 docker-compose 서비스의 .env (읽기만)
EXTRA_ENV=${EXTRA_ENV:-$HOME/k3d-secrets/extra.env}   # Mac 에서 scp 한 추가 키(REB_API_KEY 등), 권한 600
kubectl get ns $NS >/dev/null 2>&1 || kubectl create ns $NS
get() { grep -E "^$1=" "$2" 2>/dev/null | tail -1 | cut -d= -f2- || true; }
existing() { kubectl -n $NS get secret mompyeon-secrets -o "jsonpath={.data.$1}" 2>/dev/null | base64 -d 2>/dev/null || true; }
gen() { head -c 32 /dev/urandom | base64 | tr -d '/+=' | head -c 32; }
declare -A V
for k in POSTGRES_PASSWORD ADMIN_TOKEN SESSION_SECRET; do V[$k]="$(existing $k)"; [ -n "${V[$k]}" ] || V[$k]="$(gen)"; done
# 비밀번호 pepper: 한 번 만들면 절대 바꾸지 않는다(바꾸면 모든 아이디 로그인이 깨짐). 교체는 PASSWORD_PEPPER_PREVIOUS 로 옮긴 뒤.
V[PASSWORD_PEPPER]="$(existing PASSWORD_PEPPER)"; [ -n "${V[PASSWORD_PEPPER]}" ] || V[PASSWORD_PEPPER]="$(head -c 64 /dev/urandom | base64 | tr -d '/+=\n' | head -c 48)"
V[PASSWORD_PEPPER_PREVIOUS]="$(existing PASSWORD_PEPPER_PREVIOUS)"
MOLIT="$(get MOLIT_API_KEY $EXTRA_ENV)"; [ -n "$MOLIT" ] || MOLIT="$(get MOLIT_API_KEY $OLD_ENV)"   # extra.env 값이 있으면 우선
V[MOLIT_API_KEY]="$MOLIT"
V[DATA_GO_KR_API_KEY]="$(get DATA_GO_KR_API_KEY $EXTRA_ENV)"; [ -n "${V[DATA_GO_KR_API_KEY]}" ] || V[DATA_GO_KR_API_KEY]="$MOLIT"
V[VWORLD_API_KEY]="$(get VWORLD_API_KEY $OLD_ENV)"
V[SEOUL_OPEN_DATA_KEY]="$(get SEOUL_OPEN_DATA_KEY $OLD_ENV)"
V[NEXT_PUBLIC_NAVER_MAP_CLIENT_ID]="$(get NEXT_PUBLIC_NAVER_MAP_CLIENT_ID $OLD_ENV)"
for k in PUBLIC_BASE_URL REB_API_KEY ECOS_API_KEY FINLIFE_API_KEY OPENAI_API_KEY KAKAO_CLIENT_ID KAKAO_CLIENT_SECRET NAVER_LOGIN_CLIENT_ID NAVER_LOGIN_CLIENT_SECRET PORTONE_STORE_ID PORTONE_IDENTITY_CHANNEL_KEY PORTONE_API_SECRET APPLE_CLIENT_ID APPLE_TEAM_ID APPLE_KEY_ID APPLE_PRIVATE_KEY; do
  v="$(get $k $EXTRA_ENV)"; [ -n "$v" ] || v="$(existing $k)"; V[$k]="$v"
done
args=()
for k in "${!V[@]}"; do args+=(--from-literal="$k=${V[$k]}"); done
kubectl -n $NS create secret generic mompyeon-secrets "${args[@]}" --dry-run=client -o yaml | kubectl apply -f - >/dev/null
echo "secret mompyeon-secrets: $(for k in "${!V[@]}"; do [ -n "${V[$k]}" ] && printf '%s ' "$k"; done | wc -w) keys set, empty: $(for k in "${!V[@]}"; do [ -z "${V[$k]}" ] && printf '%s ' "$k"; done)"
