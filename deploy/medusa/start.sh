#!/bin/sh
set -e

cd /server/apps/backend

echo "Running Medusa database migrations (includes initial seed)..."
pnpm medusa db:migrate

ADMIN_EMAIL="${MEDUSA_ADMIN_EMAIL:-admin@medusa.local}"
ADMIN_PASSWORD="${MEDUSA_ADMIN_PASSWORD:-supersecret}"
echo "Ensuring Medusa admin user (${ADMIN_EMAIL}) exists..."
pnpm medusa user -e "$ADMIN_EMAIL" -p "$ADMIN_PASSWORD" || echo "Admin user already exists or skipped."

echo "Exporting publishable API key for storefront..."
PUB_KEY=$(cd /server/apps/storefront && node -e '
  const { Client } = require("pg");
  (async () => {
    const client = new Client({ connectionString: process.env.DATABASE_URL });
    await client.connect();
    const res = await client.query(
      "SELECT token FROM api_key WHERE type = '\''publishable'\'' AND revoked_at IS NULL ORDER BY created_at ASC LIMIT 1"
    );
    await client.end();
    if (res.rows[0]?.token) process.stdout.write(res.rows[0].token);
  })().catch((err) => { console.error(err); process.exit(1); });
')
if [ -n "$PUB_KEY" ]; then
  mkdir -p /shared
  printf 'NEXT_PUBLIC_MEDUSA_PUBLISHABLE_KEY=%s\n' "$PUB_KEY" > /shared/publishable.env
  if [ -f /server/apps/storefront/.env ] && grep -q '^NEXT_PUBLIC_MEDUSA_PUBLISHABLE_KEY=$' /server/apps/storefront/.env; then
    sed -i "s|^NEXT_PUBLIC_MEDUSA_PUBLISHABLE_KEY=$|NEXT_PUBLIC_MEDUSA_PUBLISHABLE_KEY=${PUB_KEY}|" /server/apps/storefront/.env
  fi
  echo "Publishable API key exported."
else
  echo "WARNING: No publishable API key found in api_key table."
fi

cd /server/apps/backend
echo "Starting Medusa v2 development server..."
exec pnpm dev
