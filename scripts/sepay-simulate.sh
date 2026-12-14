#!/usr/bin/env bash
# Simulate one incoming VA credit for an active Cinema hold. Never writes to PostgreSQL.
set -euo pipefail
cd "$(dirname "$0")/.."
booking=${1:-}
if [[ ! "$booking" =~ ^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$ ]]; then
  echo 'Usage: ./scripts/sepay-simulate.sh BOOKING_UUID' >&2
  exit 2
fi
bank=${SEPAY_SANDBOX_BANK_ACCOUNT_ID:-$(sed -n 's/^SEPAY_SANDBOX_BANK_ACCOUNT_ID=//p' .env)}
if [[ ! "$bank" =~ ^[0-9a-fA-F-]{36}$ ]]; then
  echo 'Missing SePay sandbox bank account ID.' >&2
  exit 2
fi
payment=$(docker compose exec -T db psql -X -U cinema -v ON_ERROR_STOP=1 -v booking="$booking" -At <<'SQL'
select p.id, upper(replace(p.merchant_reference, '-', '')), p.amount,
       p.checkout_va
from payment_attempt p
join booking b on b.id = p.booking_id
join showtime s on s.id = b.showtime_id
where b.id = :'booking'::uuid and p.provider = 'sepay' and p.status = 'PENDING'
  and p.currency = 'VND' and b.status = 'PENDING' and s.status = 'SCHEDULED'
  and least(b.expires_at, p.checkout_expires_at, s.starts_at) > now();
SQL
)
IFS='|' read -r attempt code amount va <<< "$payment"
if [[ ! "$va" =~ ^SBSEPAY[A-Z0-9]+$ || ! "$code" =~ ^CIN[A-F0-9]{32}$ || ! "$amount" =~ ^[1-9][0-9]*$ ]]; then
  echo 'No payable SePay Sandbox checkout for this booking.' >&2
  exit 1
fi
echo "Simulating $amount VND for $code in SePay Sandbox"
exec sepay --profile cinema-sandbox --env sandbox --no-input --yes --idempotency-key "$attempt" \
  sandbox simulate va_credit --bank-account "$bank" --va "$va" --amount "$amount" --override "content=$code"
