FROM python:3.13-slim@sha256:8ecf205d1da0963036b80808e1d91b2a92c6eb305ecf9e663b5b4934e33d0f1f

RUN apt-get update \
 && apt-get install --yes --no-install-recommends git=1:2.47.3-0+deb13u1 \
      faketime=0.9.10+2024-06-05+gba9ed5b2-0.6 libfaketime=0.9.10+2024-06-05+gba9ed5b2-0.6 \
 && rm -rf /var/lib/apt/lists/*
COPY requirements.txt /parser/
RUN pip install --no-cache-dir --require-hashes --only-binary :all: -r /parser/requirements.txt
# The parser with the Lua files of Scribunto that it names as a submodule.
RUN git clone --quiet https://github.com/tatuylonen/wikitextprocessor /parser/source \
 && cd /parser/source \
 && git checkout --quiet 76598f8b5db371f2b7c87d438dc20924c3118717 \
 && git submodule update --init --depth 1 --quiet \
 && pip install --no-cache-dir --no-deps --no-build-isolation . \
 && rm -rf .git
# The table of languages' names is a database that SQLite opens only where it may write beside it:
# in the other mode it reads it from a disk that it cannot write to.
RUN python -c "import mediawiki_langcodes, pathlib, sqlite3; \
path = pathlib.Path(mediawiki_langcodes.__file__).with_name('langcodes.db'); \
print(sqlite3.connect(path).execute('PRAGMA journal_mode=DELETE').fetchone())"
COPY adapter.py /parser/
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONIOENCODING=utf-8 HOME=/tmp \
    TZ=Europe/Kyiv LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    FAKETIME="2026-01-02 05:04:05" FAKETIME_DONT_FAKE_MONOTONIC=1
WORKDIR /tmp
ENTRYPOINT ["python", "/parser/adapter.py"]
