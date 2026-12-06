# docker build --build-arg UI=adjuster-ui (or tracker-ui) -f docker/ui.Dockerfile .
FROM node:22-alpine AS build
ARG UI
WORKDIR /src
COPY ${UI}/package.json ${UI}/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY ${UI}/ ./
RUN npm run build

FROM nginx:alpine
COPY docker/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist /usr/share/nginx/html
