@echo off
setlocal
if exist "%~dp0.local-python.cmd" call "%~dp0.local-python.cmd"
if defined OPENREADER_PYTHON (
  "%OPENREADER_PYTHON%" -B -X utf8 "%~dp0bridge.py" %*
  exit /b
)
where py.exe >nul 2>nul
if not errorlevel 1 (
  py -3 -B -X utf8 "%~dp0bridge.py" %*
  exit /b
)
python -B -X utf8 "%~dp0bridge.py" %*