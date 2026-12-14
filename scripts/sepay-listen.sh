#!/usr/bin/env bash
# SePay's outbound sandbox stream requires no public listener or tunnel.
set -euo pipefail
cd "$(dirname "$0")/.."
webhook_id=${SEPAY_SANDBOX_WEBHOOK_ID:-$(sed -n 's/^SEPAY_SANDBOX_WEBHOOK_ID=//p' .env)}
if [[ ! "$webhook_id" =~ ^[a-fA-F0-9-]{36}$ ]]; then
  echo 'Set SEPAY_SANDBOX_WEBHOOK_ID to your Cinema listen-only webhook UUID.' >&2
  exit 1
fi
exec sepay --env sandbox --profile cinema-sandbox webhook listen --webhook "$webhook_id" \
  --forward http://127.0.0.1:8080/api/payments/webhook/sepay
