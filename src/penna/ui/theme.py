"""Sistema de design do Penna: cores, tipografia, espaçamento e textos da interface.

Minimalista: superfícies brancas sobre um fundo cinza muito claro, uma única cor de
destaque (o azul da marca, extraído do ícone) e semânticas discretas (verde, âmbar,
vermelho) usadas só para estado. Único lugar onde esses valores são definidos.
"""
from __future__ import annotations

# --- Marca ------------------------------------------------------------------
COR_AZUL_PRINCIPAL = "#2E75C4"    # azul do ícone
COR_AZUL_HOVER     = "#2565AB"
COR_AZUL_ACTIVE    = "#1D5290"
COR_AZUL_TINT      = "#EBF3FC"    # fundo de seleção e destaque suave
COR_AZUL_BORDA     = "#CFE1F6"
COR_AZUL_DASH      = "#93B8E4"    # tracejado da área de arraste

# --- Superfícies e bordas ---------------------------------------------------
COR_BRANCO = "#FFFFFF"
COR_FUNDO  = "#F5F7FA"            # fundo da janela
COR_CARD   = "#FFFFFF"
COR_BORDA  = "#E4E8EE"
COR_BORDA_FORTE = "#CBD3DE"

# --- Texto ------------------------------------------------------------------
COR_TEXTO_TITULO = "#0F172A"
COR_TEXTO_CORPO  = "#334155"
COR_TEXTO_MEDIO  = "#64748B"
COR_TEXTO_HINT   = "#94A3B8"

# --- Semânticas -------------------------------------------------------------
COR_SUCESSO       = "#16A34A"
COR_SUCESSO_BG    = "#EEFAF2"
COR_SUCESSO_BORDA = "#A7E3BC"
COR_AVISO         = "#B45309"
COR_AVISO_BG      = "#FEF6E7"
COR_AVISO_BORDA   = "#F6D7A3"
COR_ERRO          = "#DC2626"
COR_ERRO_BG       = "#FEF0F0"
COR_ERRO_BORDA    = "#F6B8B8"

# --- Tipografia (pontos: escalam com o DPI) ---------------------------------
FONTE           = "Segoe UI"
FONTE_SEMIBOLD  = "Segoe UI Semibold"
TAM_TITULO      = 17
TAM_SECAO       = 9
TAM_CORPO       = 10
TAM_PEQUENO     = 9
TAM_MINUSCULO   = 8

# --- Geometria (pixels a 96 dpi; ver penna.ui.metrics.px) -------------------
RAIO_CARD   = 14
RAIO_BOTAO  = 10
RAIO_CHIP   = 10
ESP_XS, ESP_S, ESP_M, ESP_L, ESP_XL = 4, 8, 12, 20, 28

# --- Aliases de nomes antigos ------------------------------------------------
COR_HEADER_TOPO  = COR_BRANCO
COR_HEADER_BASE  = COR_BRANCO
COR_BORDA_CARD   = COR_BORDA
COR_TEXTO_ESCURO = COR_TEXTO_TITULO
COR_ACENTO       = COR_AZUL_PRINCIPAL
COR_ACENTO_HOVER = COR_AZUL_HOVER

# --- Textos -----------------------------------------------------------------
WINDOW_TITLE = "Penna Conversor"
DROP_HINT    = "Arraste a planilha Excel aqui"
APP_BRAND    = "Penna"
APP_SUBTITLE = "Conversor APAC-MAG para o SIA/SUS"

MSG_BLOQUEIO = (
    "A geração foi bloqueada pelo controle de consistência. "
    "Corrija os {n_err} erro(s) listados na tela e execute novamente. "
    "O arquivo TXT só é gerado quando a planilha passa sem erros "
    "(idêntico ao sistema antigo APAC-MAG)."
)
MSG_AVISOS = (
    "Planilha aceita com {n_avs} aviso(s) de inconsistência (AVS). "
    "Avisos NÃO bloqueiam a geração, igual ao sistema antigo, mas confira "
    "os itens listados antes de enviar o arquivo."
)
