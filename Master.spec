# -*- mode: python ; coding: utf-8 -*-
# =====================================================================
# PENNA MASTER — build do executavel da Secretaria
#   pyinstaller Master.spec        (ou use build_master.bat)
#   -> dist/PennaMaster.exe  (onefile)
#
# Fica na Secretaria; os setores recebem so o PennaConversor.
# Nao inclui planilhas, PDFs nem configuracao de estabelecimento:
# o Master so abre o cofre, fala com o rele e le os resumos agregados (S_PA so para
# mostrar o nome dos procedimentos nos dashboards). Pandas e openpyxl entram porque o
# analista lanca dados antigos a partir de planilhas Excel (so contagens saem dali).
# =====================================================================

a = Analysis(
    ['src/penna/master_app.py'],
    pathex=['src', '.'],
    binaries=[],
    datas=[
        ('apac_icon.ico', '.'),
        ('apac_icon.png', '.'),
        ('apac_icon_header.png', '.'),
        ('penna.ico', '.'),
        ('penna.png', '.'),
        ('penna_header.png', '.'),
        # pagina HTML do Master (estilo, script e estrutura entram na janela como texto)
        ('src/penna/ui/master/web/pagina.html', 'penna/ui/master/web'),
        ('src/penna/ui/master/web/estilo.css', 'penna/ui/master/web'),
        ('src/penna/ui/master/web/app.js', 'penna/ui/master/web'),
        # nomes dos procedimentos nos dashboards (so a tabela S_PA)
        ('dados/bases_sia/S_PA.DBF', 'dados/bases_sia'),
    ],
    hiddenimports=[
        'penna.ui.master.main',
        'penna.ui.master.app',
        'penna.ui.master.dialogos',
        'penna.ui.dashboard',
        'penna.services.master',
        'penna.services.painel_master',
        'penna.services.dados_antigos',
        'penna.ui.master.web.janela',
        'penna.ui.master.web.ponte',
        'penna.ui.master.web.pagina',
        'webview.platforms.edgechromium',
        'clr_loader',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=['reportlab', 'tkinterdnd2'],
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
    name='PennaMaster',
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
    icon='penna.ico',
)
