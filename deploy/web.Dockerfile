FROM node:22-alpine AS build
WORKDIR /app
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
ARG PUBLIC_SITE_URL
RUN STUDIO_LIVE=1 npm run build -- --configuration production,live

FROM nginx:alpine
COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/aara-wellness/browser /usr/share/nginx/html
