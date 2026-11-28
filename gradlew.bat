@echo off
setlocal
set APP_HOME=%~dp0
set GRADLE_VERSION=8.9
set GRADLE_HOME=%USERPROFILE%\.gradle\wrapper\dists\gradle-%GRADLE_VERSION%-bin\local\gradle-%GRADLE_VERSION%
if not exist "%GRADLE_HOME%\bin\gradle.bat" (
  mkdir "%USERPROFILE%\.gradle\wrapper\dists\gradle-%GRADLE_VERSION%-bin\local" 2>nul
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$u='https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip'; $z=Join-Path $env:TEMP 'gradle-8.9-bin.zip'; Invoke-WebRequest $u -OutFile $z; Expand-Archive -Force $z '%USERPROFILE%\.gradle\wrapper\dists\gradle-%GRADLE_VERSION%-bin\local'"
)
call "%GRADLE_HOME%\bin\gradle.bat" -p "%APP_HOME%" %*
