FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979 AS source
RUN apt-get update && apt-get install --yes --no-install-recommends \
    ca-certificates git=1:2.47.3-0+deb13u1
RUN git init --quiet /source && cd /source \
    && git fetch --quiet --depth 1 https://github.com/spencermountain/wtf_wikipedia.git \
        9fc66628dbe546890310571750fe77c7815b3d79 \
    && git checkout --quiet FETCH_HEAD && rm -r .git

FROM node:26-slim@sha256:a74d637856659a6f5bb7e8e815a0c9c0be1901711ae0d0279c1e8a53e8d0c27e
RUN apt-get update && apt-get install --yes --no-install-recommends \
      faketime=0.9.10+2024-06-05+gba9ed5b2-0.6 \
      libfaketime=0.9.10+2024-06-05+gba9ed5b2-0.6 \
 && rm -rf /var/lib/apt/lists/*
# Its source as it is, which Node runs without the types: the files that its authors build and keep
# beside it are older than the source, and the plugin for HTML fails there at a table.
COPY --from=source /source/package.json /parser/wtf/
COPY --from=source /source/src /parser/wtf/src
COPY --from=source /source/plugins/html/src /parser/wtf/html
COPY --from=source /source/plugins/i18n/src /parser/wtf/i18n
WORKDIR /parser
COPY wiki.mjs adapter.mjs ./
ENV HOME=/tmp TZ=UTC LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    FAKETIME="2026-01-02 03:04:05" FAKETIME_DONT_FAKE_MONOTONIC=1
ENTRYPOINT ["node", "--stack-size=4000", "/parser/adapter.mjs"]
