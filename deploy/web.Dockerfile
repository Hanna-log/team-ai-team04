# 웹 + Caddy 이미지: Node로 web을 빌드하고 결과를 Caddy에 넣는다
FROM node:20.19.5-bookworm-slim AS build
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY web/ ./
# 도움말 화면은 설명서 원본과 캡처를 빌드할 때 넣는다(ADR 0015).
COPY docs/guide /docs/guide
COPY docs/design/screenshots /docs/design/screenshots
ARG VITE_OG_ORIGIN=""
ENV VITE_OG_ORIGIN=$VITE_OG_ORIGIN
RUN rm -rf node_modules/.vite dist && npm run build

FROM caddy:2.11.9@sha256:4851e54a46b206517c574821bb5cc67f170d2156041e9fbc4c9193b45e84a75b
COPY deploy/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /web/dist /srv/web
