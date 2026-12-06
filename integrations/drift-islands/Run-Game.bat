
@echo off
setlocal
cd /d "%~dp0"
if not exist "out\DriftIslandsWicked.exe" (
    echo Missing game executable. Extract the entire archive before running.
    pause
    exit /b 2
)
start "" "%~dp0out\DriftIslandsWicked.exe" alwaysactive
