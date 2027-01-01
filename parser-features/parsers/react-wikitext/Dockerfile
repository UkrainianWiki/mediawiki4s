FROM node:26-slim@sha256:a74d637856659a6f5bb7e8e815a0c9c0be1901711ae0d0279c1e8a53e8d0c27e
WORKDIR /parser
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY wiki.mjs adapter.mjs ./
ENV HOME=/tmp NODE_ENV=production
ENTRYPOINT ["node", "--stack-size=4000", "/parser/adapter.mjs"]
