# Webinger Collab web app (React Router framework mode: server-rendered public pages + the browser app).
# Build: docker build -t collab-web frontend/   Runs `react-router-serve` on port 3000 as the non-root "node" user.
# Runtime settings (environment): API_ORIGIN (the API as this container reaches it), PUBLIC_SITE_URL, SITE_NOINDEX.

# ---- Build (http mode: talks to the Spring Boot API, never the in-browser mock) ----
FROM node:22-slim AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build:http

# ---- Run ----
FROM node:22-slim
WORKDIR /app
ENV NODE_ENV=production PORT=3000
COPY package.json package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund && npm cache clean --force
COPY --from=build /app/build ./build
USER node
EXPOSE 3000
CMD ["npx", "react-router-serve", "./build/server/index.js"]
