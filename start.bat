@echo off
cd /d "%~dp0"
start http://127.0.0.1:18080
java -jar target\videodown-0.1.0.jar
pause
