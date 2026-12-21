# Production frontend image: builds the Vite SPA, then serves it (and reverse-proxies
# /api and /uploads to the backend) from the same Caddy container that terminates HTTPS.
# This is the only container that publishes ports in docker-compose.prod.yml.
FROM node:20-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .

# Same-origin API calls: Caddy reverse-proxies /api/* to the backend on the same domain,
# so the built SPA never needs an absolute backend URL baked in at build time.
ARG VITE_API_BASE_URL=/api
ENV VITE_API_BASE_URL=$VITE_API_BASE_URL
RUN npm run build

# Caddy v2.11.9 rebuilt with two patched dependencies (docs/tasks/097). The official binary still carries
# golang.org/x/net 0.60.0 (CVE-2026-78661, fixed in 0.62.0; CVE-2026-97044 and CVE-2026-97047, fixed in 0.64.0) and
# github.com/klauspost/compress 1.20.1 (CVE-2026-116591, fixed in 1.20.2), and no Caddy release has the fixes yet (they are
# on master only). Nothing else differs: same version, no extra modules.
# Remove this stage and go back to `FROM caddy:2-alpine` once a Caddy release ships these fixes and the Trivy gate passes without it.
FROM caddy:2.11.9-builder-alpine AS caddy-build
# Pin the Go toolchain: the builder tag floats, and a build on go1.27.3 links the stdlib CVEs fixed in 1.27.5 (CI run 50630971487).
ENV GOTOOLCHAIN=go1.27.5
RUN go version && xcaddy build v2.11.9 \
    --replace golang.org/x/net=golang.org/x/net@v0.65.0 \
    --replace github.com/klauspost/compress=github.com/klauspost/compress@v1.20.3 \
    --output /usr/bin/caddy

FROM caddy:2.11.9-alpine
# Apply Alpine's published security fixes on top of the caddy:2-alpine base (so far brotli-libs CVE-2026-111497 and
# curl/libcurl CVE-2026-92392): the CI Trivy gate fails on any fixable HIGH/CRITICAL finding, and the upstream image
# lags behind Alpine's package repository. Remove once the base image is rebuilt and the gate passes without it.
# Changing this value (CI passes the run id) re-runs the upgrade below; without it a cached layer can ship packages
# that Alpine has since fixed (the Trivy gate then fails on advisories published after the layer was cached).
ARG PACKAGES_REFRESH=manual
RUN apk upgrade --no-cache
COPY --from=caddy-build /usr/bin/caddy /usr/bin/caddy
COPY --from=build /app/dist /usr/share/caddy
COPY Caddyfile /etc/caddy/Caddyfile
