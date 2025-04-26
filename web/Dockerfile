# --- Build the static bundle ------------------------------------------------------------
FROM node:22-alpine AS build
WORKDIR /app

# Dependencies first, so this layer is reused until package files change.
COPY package.json package-lock.json ./
RUN npm ci

COPY . .
RUN npm run build

# --- Serve it with nginx, which also reverse-proxies the API ----------------------------
FROM nginx:1.29-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
HEALTHCHECK --interval=30s --timeout=3s --retries=3 \
  CMD wget -q --spider http://127.0.0.1/ || exit 1
