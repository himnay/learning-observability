#!/usr/bin/env bash
# Sends orders, payments and shipments until you press Ctrl+C, so that the dashboard has something to show.
# Every tenth order is invalid (400), and some payments are over the limit (declined).
post() { curl -s -o /dev/null -H 'Content-Type: application/json' -d "$2" "http://localhost:$1"; }

for ((i = 1; ; i++)); do
  post 8085/orders "{\"product\":\"book\",\"quantity\":$((i % 10))}"
  post 8086/payments "{\"amount\":$((RANDOM % 1200))}"
  post 8087/shipments '{"product":"book","country":"DE"}'
  sleep 0.2
done
