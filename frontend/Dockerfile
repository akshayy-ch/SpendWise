# Stage 1: Build the React application
# syntax=docker/dockerfile:1
FROM node:22-alpine3.23 AS build

WORKDIR /app

# Copy dependency manifests first
COPY package.json package-lock.json ./

# Install dependencies
RUN --mount=type=cache,target=/root/.npm,sharing=locked npm ci

# Copy the remaining frontend source
COPY . .

# Generate the production build
RUN npm run build


# Stage 2: Serve the application using Nginx
FROM nginx:1.30-alpine

# Copy the production build into Nginx
COPY --from=build /app/dist /usr/share/nginx/spendwise

# Add our Nginx configuration
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80
