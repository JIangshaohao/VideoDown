@echo off
cd /d "%~dp0"

set "MYSQL_EXE=mysql"
where mysql >nul 2>nul
if not %errorlevel%==0 (
  if exist "C:\Program Files\MySQL\MySQL Server 5.6\bin\mysql.exe" set "MYSQL_EXE=C:\Program Files\MySQL\MySQL Server 5.6\bin\mysql.exe"
  if exist "C:\Program Files\MySQL\MySQL Workbench 8.0 CE\mysql.exe" set "MYSQL_EXE=C:\Program Files\MySQL\MySQL Workbench 8.0 CE\mysql.exe"
)

echo Creating MySQL database if needed...
"%MYSQL_EXE%" --host=127.0.0.1 --port=3306 --user=root --password=123456 < sql\mysql-init.sql
if not %errorlevel%==0 (
  echo Failed to initialize MySQL database. Please check MySQL is running and credentials in application-mysql.yml.
  pause
  exit /b 1
)

start http://127.0.0.1:18080
java -jar target\videodown-0.1.0.jar --spring.profiles.active=mysql
pause
