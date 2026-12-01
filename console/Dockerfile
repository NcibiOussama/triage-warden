FROM node:25-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
# npm ci installs exactly what the lock file says.
# --ignore-scripts: packages cannot run their own code during install.
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY . .
RUN npm run build

FROM alpine:3.24
# nginx comes from Alpine's own packages, which get security fixes quickly.
# The versions are not pinned on purpose: each build takes the latest fixes.
# hadolint ignore=DL3017,DL3018
RUN apk upgrade --no-cache \
    && apk add --no-cache nginx \
    && addgroup -S -g 10001 web \
    && adduser -S -u 10001 -G web web
COPY nginx.conf /etc/nginx/nginx.conf
COPY --from=build /app/dist/console/browser /usr/share/nginx/html
# A numeric, non-root user. nginx listens on 8080 because ports below 1024
# need root.
USER 10001:10001
EXPOSE 8080
# -e: write startup errors to the container output, not to a log file.
CMD ["nginx", "-e", "/dev/stderr", "-g", "daemon off;"]
