FROM python:3.13-slim@sha256:8ecf205d1da0963036b80808e1d91b2a92c6eb305ecf9e663b5b4934e33d0f1f

COPY requirements.txt /parser/
RUN pip install --no-cache-dir --require-hashes --only-binary :all: -r /parser/requirements.txt
COPY adapter.py /parser/
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONIOENCODING=utf-8 HOME=/tmp
WORKDIR /tmp
ENTRYPOINT ["python", "/parser/adapter.py"]
