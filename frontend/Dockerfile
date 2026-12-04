# ---------- Etapa 1: compilación ----------
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npx ng build --configuration production

# ---------- Etapa 2: servir con Nginx ----------
FROM nginx:1.27-alpine
# nginx sustituye ${BACKEND_URL}/${BACKEND_SCHEME} en el arranque (envsubst-on-templates.sh)
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist/frontend/browser /usr/share/nginx/html
EXPOSE 80
