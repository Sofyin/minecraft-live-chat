@echo off
REM Membuat LiveChatBridge.exe (satu file) di folder dist\
REM Butuh Python 3.10+ (centang "Add python.exe to PATH" saat memasang) dan internet.
setlocal
cd /d "%~dp0"
python -m venv .buildenv || goto :err
call .buildenv\Scripts\activate.bat || goto :err
python -m pip install --upgrade pip || goto :err
python -m pip install -r requirements.txt pyinstaller || goto :err
pyinstaller --noconfirm --clean --onefile --name LiveChatBridge ^
  --add-data "config.json;." ^
  --collect-all TikTokLive --collect-all pytchat ^
  --hidden-import tiktok_client --hidden-import youtube_client --hidden-import twitch_client ^
  --hidden-import donation_client --hidden-import saweria_client --hidden-import spotify_client ^
  --hidden-import spotify_local --hidden-import spotify_auth --hidden-import web_capture ^
  main.py || goto :err
copy /Y config.json dist\config.json >nul
echo.
echo Selesai: %~dp0dist\LiveChatBridge.exe  (config.json di sebelahnya bisa diedit)
pause
exit /b 0
:err
echo.
echo GAGAL membuat exe. Baca pesan galat di atas.
pause
exit /b 1
