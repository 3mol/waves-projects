# waves-frontend 镜像（pnpm build → nginx 托管 + 反代）。
# 构建上下文必须是 waves-frontend 目录本身：
#   docker build -t waves-frontend waves-frontend/
# 注意：与后端服务不同，前端构建上下文是子目录。

# ---------- Build stage ----------
FROM node:22-alpine AS build
WORKDIR /app

# 启用 pnpm（锁定到 11.9.0：与 CI / 本地研发的 Node 22 + pnpm 11 环境对齐）
RUN corepack enable && corepack prepare pnpm@11.9.0 --activate

# 先装依赖（命中缓存层）
# 构建脚本白名单（allowBuilds）位于 pnpm-workspace.yaml 中，随依赖清单一起 COPY。
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile

# 再构建
COPY . .
RUN pnpm build

# ---------- Runtime stage ----------
FROM nginx:alpine
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
ENV TZ=Asia/Shanghai
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
