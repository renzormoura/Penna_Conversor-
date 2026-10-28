# -*- mode: python ; coding: utf-8 -*-
# =====================================================================
# PENNA CONVERSOR BETA — o Conversor de sempre + a ficha digital (piloto)
#   pyinstaller ConversorBeta.spec   (ou use build_beta.bat)
#   -> dist/PennaConversorBeta.exe  (onefile)
#
# E o MESMO Conversor (mesmas telas, mesmas regras) com um bloco "Ficha digital" a mais, protegido por senha.
# O PennaConversor.exe de producao NAO leva a ficha: continua gerado por Conversor.spec, sem nenhuma mudanca.
# Ao abrir com --ficha, este mesmo executavel mostra so a janela da ficha (outro processo).
# =====================================================================

import os

a = Analysis(
    ['ficha/beta_main.py'],
    pathex=['src', '.'],
    binaries=[],
    datas=[
        # Icones
        ('apac_icon.ico', '.'),
        ('apac_icon.png', '.'),
        ('apac_icon_header.png', '.'),
        ('penna.ico', '.'),
        ('penna.png', '.'),
        ('penna_header.png', '.'),
        # Configuracao do estabelecimento (so quando existe — o arquivo
        # real com dados do prestador nao e versionado; sem ele o app usa
        # os valores de fabrica de penna/config/factory.py)
        ("penna_config.example.json", "."),
        *([("penna_config.json", ".")]
          if os.path.exists(os.path.join(SPECPATH, "penna_config.json"))
          else []),
        # Bases SIGTAP versionadas (validador/remessa)
        ('dados/bases_sia/S_PA.DBF', 'dados/bases_sia'),
        ('dados/bases_sia/S_DEPARA.DBF', 'dados/bases_sia'),
        ('dados/bases_sia/S_PAHA.ZBF', 'dados/bases_sia'),
        ('dados/bases_sia/S_PAPA.ZBF', 'dados/bases_sia'),
        ('dados/bases_sia/S_PAREGR.ZBF', 'dados/bases_sia'),
        ('dados/bases_sia/S_CID.ZBF', 'dados/bases_sia'),
        ('dados/bases_sia/XUPSHA.DBF', 'dados/bases_sia'),
        # Modelo da ficha PDF (template da aba OCI OFTALMOLOGIA)
        ('dados/modelo_ficha_oci_oftalmologia.xlsx', 'dados'),
        # Pagina HTML da ficha digital (estilo, script e estrutura entram na janela como texto)
        ('ficha/ui/web/pagina.html', 'ficha/ui/web'),
        ('ficha/ui/web/estilo.css', 'ficha/ui/web'),
        ('ficha/ui/web/app.js', 'ficha/ui/web'),
    ],
    hiddenimports=[
        # O PyInstaller segue os imports do pacote penna (src/penna via pathex);
        # estes garantem os pontos de entrada e os importados tardiamente.
        'penna.ui.main',
        'penna.ui.app',
        'penna.remittance',
        'penna.cards',
        'penna.reference.sigtap',
        # Ficha digital: o Conversor a carrega por import dinamico (importlib), por isso precisa ser listada
        'ficha.beta_main',
        'ficha.entrada',
        'ficha.acesso',
        'ficha.config',
        'ficha.dados.banco',
        'ficha.dados.esquema',
        'ficha.servicos.auditoria',
        'ficha.servicos.catalogo',
        'ficha.servicos.configuracao',
        'ficha.servicos.exportacao',
        'ficha.servicos.fichas',
        'ficha.servicos.importador',
        'ficha.servicos.normalizacao',
        'ficha.servicos.numeracao',
        'ficha.servicos.pacientes',
        'ficha.servicos.profissionais',
        'ficha.servicos.usuarios',
        'ficha.servicos.validacao',
        'ficha.ui.janela',
        'ficha.ui.pagina',
        'ficha.ui.ponte',
        'webview.platforms.edgechromium',
        'clr_loader',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    noarchive=False,
    optimize=0,
)
pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    a.binaries,
    a.datas,
    [],
    name='PennaConversorBeta',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,
    upx_exclude=[],
    runtime_tmpdir=None,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon='apac_icon.ico',
)
