FROM node:22-alpine
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --omit=dev --ignore-scripts
COPY server.js .
USER node
EXPOSE 8090
CMD ["node","server.js"]
