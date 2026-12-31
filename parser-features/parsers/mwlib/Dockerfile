FROM python:3.12-slim-trixie@sha256:df5f432ededef71dda688441d1e57f631b2427541ac6cce5cf65da41745d3f76 AS build

RUN apt-get update \
 && apt-get install --yes --no-install-recommends g++=4:14.2.0-1 make=4.4.1-2 re2c=4.1-1 \
 && rm -rf /var/lib/apt/lists/*
COPY requirements-build.txt requirements.txt /parser/
RUN python -m venv /parser/venv \
 && /parser/venv/bin/pip install --no-cache-dir --require-hashes --only-binary :all: \
      -r /parser/requirements-build.txt \
 && PATH="/parser/venv/bin:$PATH" pip install --no-cache-dir --require-hashes \
      --no-build-isolation -r /parser/requirements.txt

FROM python:3.12-slim-trixie@sha256:df5f432ededef71dda688441d1e57f631b2427541ac6cce5cf65da41745d3f76
RUN apt-get update \
 && apt-get install --yes --no-install-recommends \
      faketime=0.9.10+2024-06-05+gba9ed5b2-0.6 libfaketime=0.9.10+2024-06-05+gba9ed5b2-0.6 \
      locales-all=2.41-12+deb13u6 \
 && rm -rf /var/lib/apt/lists/*
COPY --from=build /parser/venv /parser/venv
COPY adapter.py /parser/
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONIOENCODING=utf-8 HOME=/tmp \
    TZ=Europe/Kyiv LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    FAKETIME="2026-01-02 05:04:05" FAKETIME_DONT_FAKE_MONOTONIC=1
WORKDIR /tmp
ENTRYPOINT ["/parser/venv/bin/python", "/parser/adapter.py"]
