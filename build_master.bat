@echo off
setlocal
cd /d "%~dp0"

echo ================================================
echo  PENNA MASTER - Gerar executavel da Secretaria
echo ================================================
echo.

if not exist ".venv\Scripts\python.exe" (
    echo ERRO: ambiente virtual .venv nao encontrado. Rode build_exe.bat uma vez para cria-lo.
    goto erro
)
set "PY=%~dp0.venv\Scripts\python.exe"

"%PY%" -m PyInstaller Master.spec --noconfirm --clean
if errorlevel 1 goto erro

echo.
echo Pronto: dist\PennaMaster.exe
goto fim

:erro
echo.
echo Falhou. Veja as mensagens acima.
exit /b 1

:fim
endlocal
