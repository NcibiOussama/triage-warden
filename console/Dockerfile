FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
# npm ci installs exactly what the lock file says.
# --ignore-scripts: packages cannot run their own code during install.
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY . .
RUN npm run build

# This nginx image runs as a normal user, not root, and listens on 8080.
FROM nginxinc/nginx-unprivileged:1.29-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/console/browser /usr/share/nginx/html
EXPOSE 8080
