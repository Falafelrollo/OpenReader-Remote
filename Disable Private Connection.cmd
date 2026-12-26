@echo off
"%ProgramFiles%\Tailscale\tailscale.exe" serve --https=443 off
"%ProgramFiles%\Tailscale\tailscale.exe" serve status
pause

