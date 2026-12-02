FROM python:3.14-slim
WORKDIR /app
COPY . .
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 KONTUR_DB=/data/kontur-v1.sqlite3 HOST=0.0.0.0 PORT=8787 KONTUR_LOG_FORMAT=json
EXPOSE 8787
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD python -c "import os, urllib.request; urllib.request.urlopen('http://127.0.0.1:%s/healthz' % os.environ.get('PORT', '8787'), timeout=4)"
CMD ["python", "app.py"]
