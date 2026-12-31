# syntax=docker/dockerfile:1
FROM node:22-alpine@sha256:83d923b3c7447fd998cbada9d918d67f64efc7375a104f4ce681f0e8cd496400 AS build
WORKDIR /site
COPY package.json package-lock.json ./
# Packages may not run their own scripts while they are installed
RUN --mount=type=cache,target=/root/.npm npm ci --ignore-scripts --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.31-alpine@sha256:b5047b9b76845eac124358373c6852377c52e4b05834a47647e955dd91cb8f1e
# Alpine fixes that are newer than the base image
USER root
RUN apk upgrade --no-cache
USER 101
# Only this setting is filled in when the container starts
ENV NGINX_ENVSUBST_FILTER=^KEYCLOAK_PUBLIC_URL$
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /site/dist /usr/share/nginx/html
