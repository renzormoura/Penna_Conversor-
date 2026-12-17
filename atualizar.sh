#!/usr/bin/env bash
# Atualiza o Penna Web no servidor a partir do GitHub, sem mexer nos dados.
#
#   ./atualizar.sh            atualiza se houver versao nova
#   ./atualizar.sh --forcar   refaz a imagem mesmo sem versao nova
#   ./atualizar.sh --so-backup  apenas faz a copia do banco
#
# O que faz, nesta ordem: confere o ambiente, faz a copia do banco (pg_dump), baixa a versao nova (git pull),
# refaz a imagem e reinicia o site, e espera ele ficar saudavel. Se a imagem nova nao compilar, o site
# antigo continua no ar. O banco fica no volume do Docker e NUNCA e apagado por este script.
set -euo pipefail

RAMO="${PENNA_RAMO:-publicacao}"
GUARDAR_BACKUPS="${PENNA_BACKUPS:-14}"

cd "$(dirname "$0")"

FORCAR=0
SO_BACKUP=0
for arg in "$@"; do
  case "$arg" in
    --forcar) FORCAR=1 ;;
    --so-backup) SO_BACKUP=1 ;;
    -h|--help) sed -n '2,11p' "$0"; exit 0 ;;
    *) echo "Opcao desconhecida: $arg (use --forcar, --so-backup ou --help)"; exit 2 ;;
  esac
done

falha() { echo "ERRO: $*" >&2; exit 1; }
passo() { echo; echo "==> $*"; }

# ---------------------------------------------------------------- ambiente
passo "Conferindo o ambiente"
command -v git >/dev/null || falha "git nao esta instalado."
command -v docker >/dev/null || falha "docker nao esta instalado."
docker compose version >/dev/null 2>&1 || falha "o plugin 'docker compose' nao esta instalado (veja LEIA-ME_SERVIDOR.txt)."
[ -f docker-compose.yml ] || falha "docker-compose.yml nao esta nesta pasta. Rode o script de dentro da pasta do projeto."
[ -f .env ] || falha "falta o arquivo .env com POSTGRES_PASSWORD (veja LEIA-ME_SERVIDOR.txt)."
grep -q '^POSTGRES_PASSWORD=.\+' .env || falha "o .env nao define POSTGRES_PASSWORD."
[ -f config/penna_config.json ] || echo "AVISO: config/penna_config.json nao existe; o TXT fica bloqueado ate voce criar (veja LEIA-ME_SERVIDOR.txt)."

# o nome do projeto define o nome dos volumes: se mudar, o Docker cria um banco novo e vazio
if ! grep -q '^COMPOSE_PROJECT_NAME=.\+' .env; then
  echo "AVISO: o .env nao tem COMPOSE_PROJECT_NAME=penna. Sem isso, o nome dos volumes depende do nome da pasta"
  echo "       e um clone em outra pasta criaria um banco vazio. Veja LEIA-ME_SERVIDOR.txt."
fi

ATUAL="$(git rev-parse HEAD)"

# ---------------------------------------------------------------- versao nova?
passo "Procurando versao nova no GitHub (ramo $RAMO)"
git fetch --quiet origin "$RAMO"
NOVA="$(git rev-parse "origin/$RAMO")"
if [ "$SO_BACKUP" -eq 0 ] && [ "$ATUAL" = "$NOVA" ] && [ "$FORCAR" -eq 0 ]; then
  echo "Ja esta na versao mais recente (${ATUAL:0:7}). Nada a fazer."
  exit 0
fi
echo "Versao em uso: ${ATUAL:0:7}   |   versao nova: ${NOVA:0:7}"

# ---------------------------------------------------------------- copia do banco
passo "Copia de seguranca do banco"
mkdir -p backups
DB_ID="$(docker compose ps -q db 2>/dev/null || true)"
if [ -n "$DB_ID" ] && [ "$(docker inspect -f '{{.State.Running}}' "$DB_ID")" = "true" ]; then
  ARQ="backups/penna_$(date +%Y-%m-%d_%H%M%S)_${ATUAL:0:7}.dump"
  if docker compose exec -T db pg_dump -U penna -Fc penna > "$ARQ"; then
    echo "Copia salva em $ARQ ($(du -h "$ARQ" | cut -f1))"
    # fotos/PDFs dos encaminhamentos do Atendimento (ficam numa pasta do servidor, nao no banco); sem a pasta, nada a copiar
    ANX="${ARQ%.dump}_anexos.tar.gz"
    if docker compose exec -T penna-web sh -c 'test -d /var/penna/PennaConversor/atendimento' >/dev/null 2>&1; then
      if docker compose exec -T penna-web tar -czf - -C /var/penna/PennaConversor atendimento > "$ANX"; then
        echo "Anexos do Atendimento salvos em $ANX ($(du -h "$ANX" | cut -f1))"
      else
        rm -f "$ANX"
        falha "a copia dos anexos do Atendimento falhou; nada foi atualizado."
      fi
    fi
  else
    rm -f "$ARQ"
    falha "a copia do banco falhou; nada foi atualizado."
  fi
  # guarda so as ultimas copias
  ls -1t backups/penna_*.dump 2>/dev/null | tail -n +"$((GUARDAR_BACKUPS + 1))" | xargs -r rm -f --
  ls -1t backups/penna_*_anexos.tar.gz 2>/dev/null | tail -n +"$((GUARDAR_BACKUPS + 1))" | xargs -r rm -f --
else
  echo "O banco ainda nao esta rodando (primeira instalacao?); sem copia desta vez."
fi
[ "$SO_BACKUP" -eq 1 ] && { echo; echo "Pronto (so a copia)."; exit 0; }

# ---------------------------------------------------------------- codigo novo
passo "Baixando a versao nova"
git checkout --quiet "$RAMO" 2>/dev/null || git checkout --quiet -b "$RAMO" "origin/$RAMO"
git pull --ff-only --quiet origin "$RAMO" \
  || falha "o git pull nao conseguiu avancar (alteracao local nos arquivos do servidor?). Nada foi reiniciado."
echo "Agora em $(git rev-parse --short HEAD): $(git log -1 --pretty=%s)"

# ---------------------------------------------------------------- imagem e reinicio
passo "Montando a imagem nova (se falhar, o site atual continua no ar)"
docker compose build || falha "a imagem nao compilou. O site antigo segue rodando. Voltar o codigo: git checkout ${ATUAL:0:7}"

passo "Reiniciando o site (o volume do banco e mantido)"
docker compose up -d --remove-orphans

passo "Esperando o site ficar saudavel"
WEB_ID="$(docker compose ps -q penna-web)"
for _ in $(seq 1 30); do
  ESTADO="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$WEB_ID" 2>/dev/null || echo desconhecido)"
  [ "$ESTADO" = "healthy" ] && break
  sleep 3
done

if [ "${ESTADO:-}" != "healthy" ]; then
  echo
  echo "O site NAO ficou saudavel (estado: ${ESTADO:-?}). Ultimas linhas do registro:"
  docker compose logs --tail 40 penna-web || true
  echo
  echo "Para voltar a versao anterior:"
  echo "  git checkout ${ATUAL:0:7} && docker compose up -d --build"
  echo "(o banco nao foi tocado; a copia de antes da atualizacao esta em backups/)"
  exit 1
fi

docker image prune -f >/dev/null 2>&1 || true
echo
echo "Penna Web atualizado para $(git rev-parse --short HEAD) e saudavel."
