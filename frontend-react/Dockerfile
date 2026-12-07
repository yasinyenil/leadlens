# The LeadLens React frontend image (ADR-0015): the Vite build served by nginx, which also proxies /api and the
# health check to the backend, so the SPA and the API share one origin (session cookie and XSRF work without CORS,
# ADR-0009). Same nginx template and same contract with compose as frontend/Dockerfile, so the two are interchangeable.

FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.29-alpine
# templates/*.template are rendered with envsubst at startup: LEADLENS_BACKEND is where /api goes
ENV LEADLENS_BACKEND=http://backend:8080
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY nginx/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
HEALTHCHECK --interval=10s --timeout=3s --start-period=10s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1/nginx-health || exit 1
