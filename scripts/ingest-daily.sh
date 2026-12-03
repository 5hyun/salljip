#!/usr/bin/env bash
# 매일 새벽 3시(KST) 국토부 실거래 수집. 최근 3개월은 다시 받아 늦은 신고·취소를 반영한다.
set -uo pipefail
ROOT="$HOME/apps/salljip"
LOG_DIR="$ROOT/logs"
mkdir -p "$LOG_DIR"
LOG="$LOG_DIR/ingest-$(TZ=Asia/Seoul date +%Y%m%d).log"

exec 9>"$LOG_DIR/ingest.lock"
if ! flock -n 9; then
  echo "$(date -Is) 이전 수집이 아직 실행 중이라 건너뜀" >> "$LOG"
  exit 0
fi

cd "$ROOT"
echo "$(date -Is) 수집 시작" >> "$LOG"
docker compose run --rm --no-deps -T api \
  --housing-lab.ingest.region=11350 \
  --housing-lab.ingest.refresh-recent-months=3 \
  --housing-lab.ingest.geocode=true >> "$LOG" 2>&1
code=$?
echo "$(date -Is) 수집 종료 (exit $code)" >> "$LOG"

find "$LOG_DIR" -name 'ingest-*.log' -mtime +14 -delete
exit $code
