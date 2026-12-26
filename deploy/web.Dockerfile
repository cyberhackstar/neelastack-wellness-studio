FROM --platform=$BUILDPLATFORM node:22-alpine AS build
WORKDIR /app
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
ARG PUBLIC_SITE_URL
RUN npx ng build --configuration production,live && \
    cp -r dist/aara-wellness/browser /app/production-pages && \
    STUDIO_LIVE=1 PUBLIC_SITE_URL=https://studio-origin.invalid node seo.mjs /app/production-pages && \
    cd /app/production-pages && find . -type f ! -name index.html ! -name sitemap.xml ! -name robots.txt -delete && \
    cd /app && STUDIO_LIVE=1 node seo.mjs

FROM nginx:alpine
COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/aara-wellness/browser /usr/share/nginx/html
COPY --from=build /app/production-pages/ /opt/production-pages/
COPY --chmod=755 deploy/site.sh /docker-entrypoint.d/40-site.sh
