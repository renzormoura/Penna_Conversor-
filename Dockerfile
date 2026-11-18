# Penna Web (ficha digital no navegador). Veja docs/PENNA_WEB.md.
FROM python:3.10-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    PYTHONPATH=/app/src:/app \
    PENNA_HOST=0.0.0.0 \
    PENNA_PORT=8000 \
    LOCALAPPDATA=/var/penna

# usuário sem privilégios; /config é onde o programa procura o penna_config.json (pasta de trabalho)
RUN useradd --system --uid 10001 --user-group --no-create-home penna \
    && mkdir -p /app /config /var/penna \
    && chown penna:penna /config /var/penna

WORKDIR /app

# dependências antes do código: a camada só refaz quando o requirements-web.txt muda
COPY requirements-web.txt .
RUN pip install -r requirements-web.txt

# só o que o programa usa (o resto do projeto fica de fora; veja .dockerignore)
COPY src/ src/
COPY ficha/ ficha/
COPY dados/ dados/
COPY penna_header.png .

# pastas que o programa grava (histórico de remessas) ou pode criar (cache do SIGTAP) precisam ser do usuário do programa
RUN mkdir -p dados/remessas dados/sigtap_cache && chown -R penna:penna dados

USER penna
WORKDIR /config
VOLUME ["/app/dados/remessas", "/var/penna", "/app/dados/sigtap_cache"]
EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD ["python", "-c", "import os, urllib.request; urllib.request.urlopen('http://127.0.0.1:%s/healthz' % os.environ.get('PENNA_PORT', '8000'), timeout=4)"]

CMD ["python", "-m", "ficha.web"]
