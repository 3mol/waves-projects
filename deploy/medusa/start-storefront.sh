#!/bin/sh
set -e

if [ -z "$NEXT_PUBLIC_MEDUSA_PUBLISHABLE_KEY" ]; then
  echo "Waiting for Medusa publishable API key in /shared/publishable.env..."
  i=0
  while [ ! -s /shared/publishable.env ] && [ "$i" -lt 90 ]; do
    sleep 2
    i=$((i + 1))
  done
  if [ -s /shared/publishable.env ]; then
    set -a
    . /shared/publishable.env
    set +a
  fi
fi

if [ -z "$NEXT_PUBLIC_MEDUSA_PUBLISHABLE_KEY" ]; then
  echo "ERROR: NEXT_PUBLIC_MEDUSA_PUBLISHABLE_KEY is still empty."
  exit 1
fi

cd /server/apps/storefront
echo "Starting Medusa Next.js Storefront on 0.0.0.0:8000..."
exec pnpm exec next dev -p 8000 -H 0.0.0.0
