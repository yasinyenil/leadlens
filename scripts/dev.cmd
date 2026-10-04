@echo off
rem Windows entry point for dev.sh.
rem
rem PowerShell and cmd do not run .sh files: typing "dev.sh start" hands the file to whatever Windows has
rem registered for the extension, which is usually an editor. This wrapper passes it to Git Bash instead.
rem
rem   .\scripts\dev.cmd start | stop | status | logs
rem
rem "start" runs the React frontend on http://localhost:5173 (ADR-0015); "start angular" runs the Angular one
rem on 4200 instead.
rem
rem Ctrl+C still reaches dev.sh, so "start" shuts everything down the same way it does on Linux.
setlocal

set "GIT_BASH=%ProgramFiles%\Git\bin\bash.exe"
if not exist "%GIT_BASH%" set "GIT_BASH=%ProgramFiles(x86)%\Git\bin\bash.exe"
if not exist "%GIT_BASH%" set "GIT_BASH=%LOCALAPPDATA%\Programs\Git\bin\bash.exe"
if not exist "%GIT_BASH%" (
  echo [dev] Git Bash was not found. Install it with: winget install -e --id Git.Git --source winget
  exit /b 1
)

"%GIT_BASH%" "%~dp0dev.sh" %*
exit /b %ERRORLEVEL%
