#!/usr/bin/env sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
SRC_DIR="$SCRIPT_DIR/src"

if [ ! -d "$SRC_DIR" ]; then
  echo "Cloning medusajs/dtc-starter into $SRC_DIR..."
  git clone --depth 1 https://github.com/medusajs/dtc-starter.git "$SRC_DIR"
else
  echo "Repository already present at $SRC_DIR, skipping clone."
fi

if [ ! -f "$SRC_DIR/apps/backend/.env" ]; then
  cp "$SRC_DIR/apps/backend/.env.template" "$SRC_DIR/apps/backend/.env"
  echo "Created apps/backend/.env from template."
fi

if [ ! -f "$SRC_DIR/apps/storefront/.env" ]; then
  cp "$SRC_DIR/apps/storefront/.env.template" "$SRC_DIR/apps/storefront/.env"
  echo "Created apps/storefront/.env from template."
fi

cat > "$SRC_DIR/apps/backend/medusa-config.ts" <<'EOF'
import { loadEnv, defineConfig } from '@medusajs/framework/utils'

loadEnv(process.env.NODE_ENV || 'development', process.cwd())

const isDev = process.env.NODE_ENV === 'development'

module.exports = defineConfig({
  projectConfig: {
    databaseUrl: process.env.DATABASE_URL,
    redisUrl: process.env.REDIS_URL,
    databaseDriverOptions: isDev
      ? {
          ssl: false,
          sslmode: 'disable',
        }
      : undefined,
    http: {
      storeCors: process.env.STORE_CORS!,
      adminCors: process.env.ADMIN_CORS!,
      authCors: process.env.AUTH_CORS!,
      jwtSecret: process.env.JWT_SECRET || 'supersecret',
      cookieSecret: process.env.COOKIE_SECRET || 'supersecret',
    },
  },
  admin: {
    vite: () => {
      return {
        server: {
          host: '0.0.0.0',
          allowedHosts: ['localhost', '.localhost', '127.0.0.1'],
          hmr: {
            port: 5173,
            clientPort: 5173,
          },
        },
      }
    },
  },
})
EOF

echo "Updated apps/backend/medusa-config.ts for Docker local development."

# Split server-side internal URL (MEDUSA_BACKEND_URL) from browser-side URL
# (NEXT_PUBLIC_MEDUSA_BACKEND_URL) so SSR uses http://medusa:9000 and browser uses http://localhost:9000.
STOREFRONT_CONFIG="$SRC_DIR/apps/storefront/src/lib/config.ts"
if [ -f "$STOREFRONT_CONFIG" ] && ! grep -q 'typeof window === "undefined" && process.env.MEDUSA_BACKEND_URL' "$STOREFRONT_CONFIG"; then
  node -e '
    const fs = require("fs");
    const p = process.argv[1];
    let s = fs.readFileSync(p, "utf8");
    const from = `if (process.env.NEXT_PUBLIC_MEDUSA_BACKEND_URL) {\n  MEDUSA_BACKEND_URL = process.env.NEXT_PUBLIC_MEDUSA_BACKEND_URL\n}`;
    const to = `if (typeof window === "undefined" && process.env.MEDUSA_BACKEND_URL) {\n  MEDUSA_BACKEND_URL = process.env.MEDUSA_BACKEND_URL\n} else if (process.env.NEXT_PUBLIC_MEDUSA_BACKEND_URL) {\n  MEDUSA_BACKEND_URL = process.env.NEXT_PUBLIC_MEDUSA_BACKEND_URL\n}`;
    if (s.includes(from)) {
      fs.writeFileSync(p, s.replace(from, to));
      console.log("Patched apps/storefront/src/lib/config.ts for dual backend URLs.");
    }
  ' "$STOREFRONT_CONFIG"
fi

STOREFRONT_MIDDLEWARE="$SRC_DIR/apps/storefront/src/middleware.ts"
if [ -f "$STOREFRONT_MIDDLEWARE" ] && ! grep -q 'process.env.MEDUSA_BACKEND_URL || process.env.NEXT_PUBLIC_MEDUSA_BACKEND_URL' "$STOREFRONT_MIDDLEWARE"; then
  node -e '
    const fs = require("fs");
    const p = process.argv[1];
    let s = fs.readFileSync(p, "utf8");
    const from = `const BACKEND_URL = process.env.NEXT_PUBLIC_MEDUSA_BACKEND_URL`;
    const to = `const BACKEND_URL =\n  process.env.MEDUSA_BACKEND_URL || process.env.NEXT_PUBLIC_MEDUSA_BACKEND_URL`;
    if (s.includes(from)) {
      fs.writeFileSync(p, s.replace(from, to));
      console.log("Patched apps/storefront/src/middleware.ts for dual backend URLs.");
    }
  ' "$STOREFRONT_MIDDLEWARE"
fi

STOREFRONT_ORDERS="$SRC_DIR/apps/storefront/src/lib/data/orders.ts"
if [ -f "$STOREFRONT_ORDERS" ] && grep -q 'cache: "force-cache"' "$STOREFRONT_ORDERS"; then
  node -e '
    const fs = require("fs");
    const p = process.argv[1];
    let s = fs.readFileSync(p, "utf8");
    s = s.replace(/cache: "force-cache"/g, `cache: "no-store"`);
    fs.writeFileSync(p, s);
    console.log("Patched apps/storefront/src/lib/data/orders.ts to use cache: no-store.");
  ' "$STOREFRONT_ORDERS"
fi

echo "Bootstrap complete. Next:"
echo "  docker compose -f deploy/medusa/docker-compose.yml build medusa"
echo "  docker compose -f deploy/medusa/docker-compose.yml up -d"
