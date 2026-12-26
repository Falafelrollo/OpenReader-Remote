@echo off
set "TAIL=%ProgramFiles%\Tailscale\tailscale.exe"
if not exist "%TAIL%" (echo Install Tailscale on PC first. & pause & exit /b 1)
"%TAIL%" status
if errorlevel 1 (echo Sign in to Tailscale, then try again. & pause & exit /b 1)
"%TAIL%" serve --bg 8770
if errorlevel 1 (echo Private Serve not enabled. Follow the Tailscale prompt, then retry. & pause & exit /b 1)
"%TAIL%" serve status
echo Enter the private https://...ts.net address in OpenReader Remote.
pause

