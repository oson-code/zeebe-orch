FROM node:24-alpine
WORKDIR /builder
COPY package.json package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund && npm cache clean --force
COPY src src
COPY shims shims
ENV NODE_ENV=production
USER node
CMD ["node", "src/main.js"]
