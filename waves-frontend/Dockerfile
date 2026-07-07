# waves-frontend 镜像（pnpm build → nginx 托管 + 反代）。
# 构建上下文必须是 waves-frontend 目录本身：
#   docker build -t waves-frontend waves-frontend/
# 注意：与后端服务不同，前端构建上下文是子目录。

# ---------- Build stage ----------
FROM node:20-alpine AS build
WORKDIR /app

# 启用 pnpm（锁定到 9.x：与 Node 20 兼容，与 lockfileVersion 9.0 匹配）
RUN corepack enable && corepack prepare pnpm@9.15.0 --activate

# 先装依赖（命中缓存层）
# 注意：不 COPY pnpm-workspace.yaml —— 该文件只在 pnpm 10+ 用于 allowBuilds，
#       pnpm 9.x 见到 workspace 文件但缺 packages 字段会报错。
COPY package.json pnpm-lock.yaml ./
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
