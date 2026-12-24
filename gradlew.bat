@echo off
setlocal
set VERSION=8.9
set SHA256=d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab
if defined GRADLE_USER_HOME (set BASE=%GRADLE_USER_HOME%\caches\mrdz-gradle) else (set BASE=%USERPROFILE%\.gradle\caches\mrdz-gradle)
set DIST=%BASE%\gradle-%VERSION%
where gradle >nul 2>nul
if %ERRORLEVEL%==0 (gradle %* & exit /b %ERRORLEVEL%)
if not exist "%DIST%\bin\gradle.bat" (
  if not exist "%BASE%" mkdir "%BASE%"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest 'https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip' -OutFile '%BASE%\gradle-%VERSION%-bin.zip'; $h=(Get-FileHash '%BASE%\gradle-%VERSION%-bin.zip' -Algorithm SHA256).Hash.ToLower(); if ($h -ne '%SHA256%') { throw 'Gradle ZIP SHA-256 mismatch' }; Expand-Archive -Force '%BASE%\gradle-%VERSION%-bin.zip' '%BASE%'"
  if errorlevel 1 exit /b 1
)
call "%DIST%\bin\gradle.bat" %*
