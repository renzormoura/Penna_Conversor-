@echo off
setlocal
cd /d "%~dp0"

echo ================================================
echo  PENNA BETA - ficha digital (abre na tela de login)
echo ================================================
echo.
echo Gera dist\PennaConversorBeta.exe. O PennaConversor.exe de producao NAO e tocado.
echo.

set "PY=%~dp0.venv\Scripts\python.exe"
if not exist "%PY%" (
    echo ERRO: ambiente virtual nao encontrado em .venv. Rode build_exe.bat uma vez antes.
    goto erro
)

"%PY%" -m PyInstaller ConversorBeta.spec --noconfirm
if errorlevel 1 goto erro

echo.
echo Pronto: dist\PennaConversorBeta.exe
pause
exit /b 0

:erro
echo.
echo Falhou. Veja as mensagens acima.
pause
exit /b 1
