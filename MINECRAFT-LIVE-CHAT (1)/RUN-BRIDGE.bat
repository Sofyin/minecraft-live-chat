@echo off
title Minecraft Live Chat - Bridge
setlocal
cd /d "%~dp0bridge" || (echo Folder "bridge" tidak ditemukan. & pause & exit /b 1)

REM ---- Setup: hanya dijalankan SEKALI (selama .venv\.setup_ok belum ada) ----
if exist ".venv\.setup_ok" goto :run

echo Setup pertama kali, mohon tunggu...

REM Pilih Python yang paling cocok: 3.12 dulu, lalu 3.13, 3.14, 3.15 (3.12 ke atas).
set "PYV="
for %%V in (3.12 3.13 3.14 3.15) do (
    if not defined PYV (
        py -%%V -c "import sys" >nul 2>nul && set "PYV=%%V"
    )
)

if not exist ".venv\Scripts\python.exe" (
    if defined PYV (
        echo Memakai Python %PYV%
        py -%PYV% -m venv .venv
    ) else (
        echo Launcher "py" tidak menemukan versi yang cocok, mencoba "python" biasa...
        python -m venv .venv
    )
)
if not exist ".venv\Scripts\python.exe" (
    echo.
    echo Python 3.12 ke atas tidak ditemukan. Pasang Python 3.12 atau lebih baru dari python.org
    echo dan centang "Add python.exe to PATH" saat memasang.
    pause
    exit /b 1
)

".venv\Scripts\python.exe" -m pip install -r requirements.txt
if errorlevel 1 (
    echo.
    echo Gagal memasang paket. Coba pasang Python 3.12 dari python.org ^(boleh berdampingan dengan yang lama^),
    echo hapus folder "bridge\.venv", lalu jalankan file ini lagi.
    pause
    exit /b 1
)
echo ok> ".venv\.setup_ok"

:run
".venv\Scripts\python.exe" main.py %*
echo.
echo Bridge stopped.
pause
