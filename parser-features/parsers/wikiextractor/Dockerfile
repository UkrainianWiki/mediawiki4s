FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979 AS source
RUN apt-get update && apt-get install --yes --no-install-recommends \
    ca-certificates git=1:2.47.3-0+deb13u1
RUN git init --quiet /source && cd /source \
    && git fetch --quiet --depth 1 https://github.com/WikiExtractor/wikiextractor.git \
        eeaae048eaa3057c9cd5dfb992eb42104a7a5174 \
    && git checkout --quiet FETCH_HEAD && rm -r .git

FROM python:3.13-slim@sha256:8ecf205d1da0963036b80808e1d91b2a92c6eb305ecf9e663b5b4934e33d0f1f
# It needs nothing but Python.
COPY --from=source /source/wikiextractor /parser/wikiextractor
COPY adapter.py /parser/
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONIOENCODING=utf-8 HOME=/tmp
WORKDIR /tmp
ENTRYPOINT ["python", "/parser/adapter.py"]
