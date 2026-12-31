FROM python:3.13-slim@sha256:8ecf205d1da0963036b80808e1d91b2a92c6eb305ecf9e663b5b4934e33d0f1f

RUN apt-get update \
 && apt-get install --yes --no-install-recommends \
      faketime=0.9.10+2024-06-05+gba9ed5b2-0.6 libfaketime=0.9.10+2024-06-05+gba9ed5b2-0.6 \
 && rm -rf /var/lib/apt/lists/*
COPY requirements.txt /parser/
RUN pip install --no-cache-dir --require-hashes --only-binary :all: -r /parser/requirements.txt
COPY adapter.py /parser/
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONIOENCODING=utf-8 HOME=/tmp \
    TZ=Europe/Kyiv LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    FAKETIME="2026-01-02 05:04:05" FAKETIME_DONT_FAKE_MONOTONIC=1
WORKDIR /tmp
ENTRYPOINT ["python", "/parser/adapter.py"]
