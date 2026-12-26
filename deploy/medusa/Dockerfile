FROM node:22-alpine

WORKDIR /server

RUN npm install -g pnpm@10.11.1

ENV CI=true \
    MEDUSA_DISABLE_TELEMETRY=true \
    npm_config_update_notifier=false

COPY src/package.json src/pnpm-lock.yaml src/pnpm-workspace.yaml src/turbo.json src/.npmrc ./
COPY src/apps/backend/package.json ./apps/backend/
COPY src/apps/storefront/package.json ./apps/storefront/

RUN pnpm install --frozen-lockfile --reporter=append-only --config.manage-package-manager-versions=false

COPY src/ .
COPY start.sh /usr/local/bin/medusa-start.sh
COPY start-storefront.sh /usr/local/bin/medusa-start-storefront.sh
RUN chmod +x /usr/local/bin/medusa-start.sh /usr/local/bin/medusa-start-storefront.sh

EXPOSE 9000 5173 8000

ENTRYPOINT ["/usr/local/bin/medusa-start.sh"]
