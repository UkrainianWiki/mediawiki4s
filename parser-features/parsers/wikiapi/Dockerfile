FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979 AS sources
RUN apt-get update && apt-get install --yes --no-install-recommends \
    ca-certificates git=1:2.47.3-0+deb13u1
# wikiapi asks for the latest CeJS, which has the parser: both are taken at a commit.
RUN git init --quiet /wikiapi && cd /wikiapi \
    && git fetch --quiet --depth 1 https://github.com/kanasimi/wikiapi.git \
        55a77333f77845248e82b8623b1bf5485d00094c \
    && git checkout --quiet FETCH_HEAD && rm -r .git
RUN git init --quiet /cejs && cd /cejs \
    && git fetch --quiet --depth 1 https://github.com/kanasimi/CeJS.git \
        4adfeab094b93359cd60b0193218b21ab64f006d \
    && git checkout --quiet FETCH_HEAD && rm -r .git

FROM node:26-slim@sha256:a74d637856659a6f5bb7e8e815a0c9c0be1901711ae0d0279c1e8a53e8d0c27e
COPY --from=sources /wikiapi /parser/node_modules/wikiapi
COPY --from=sources /cejs /parser/node_modules/cejs
WORKDIR /parser
RUN apt-get update && apt-get install --yes --no-install-recommends \
      faketime=0.9.10+2024-06-05+gba9ed5b2-0.6 \
      libfaketime=0.9.10+2024-06-05+gba9ed5b2-0.6 \
 && rm -rf /var/lib/apt/lists/*
COPY adapter.js api.js ./
ENV HOME=/tmp TZ=UTC LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    FAKETIME="2026-01-02 03:04:05" FAKETIME_DONT_FAKE_MONOTONIC=1
ENTRYPOINT ["node", "--stack-size=4000", "/parser/adapter.js"]
