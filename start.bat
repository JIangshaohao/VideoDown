@echo off
chcp 65001 >nul 2>&1
setlocal enabledelayedexpansion
cd /d "%~dp0"

:: ========================================================
:: 外部工具路径集中管理
:: yt-dlp / ffmpeg / ffprobe 统一放在 E:\WorkSoft\yt-dlp
:: ========================================================
set "TOOL_DIR=E:\WorkSoft\yt-dlp"

if not exist "%TOOL_DIR%" (
    mkdir "%TOOL_DIR%"
    if exist "%TOOL_DIR%" (
        echo [INFO] 已创建工具目录: %TOOL_DIR%
    ) else (
        echo [ERROR] 无法创建工具目录: %TOOL_DIR%，请手动创建。
    )
)

if exist "%TOOL_DIR%" (
    set "PATH=%TOOL_DIR%;%PATH%"
    echo [INFO] 已添加工具目录到 PATH: %TOOL_DIR%
)

:: ========================================================
:: 工具二进制文件自动迁移
:: 如果目标目录缺少文件，尝试从 PATH 中定位并复制
:: ========================================================
call :migrate_tool yt-dlp.exe
call :migrate_tool ffmpeg.exe
call :migrate_tool ffprobe.exe
call :migrate_deno
goto :migrate_done

:migrate_tool
set "_TOOL_NAME=%~1"
if exist "%TOOL_DIR%\%_TOOL_NAME%" (
    echo [INFO] %_TOOL_NAME% 已存在于集中目录，跳过。
    goto :eof
)
set "_TOOL_SRC="
for /f "delims=" %%a in ('where !_TOOL_NAME! 2^>nul') do (
    if not defined _TOOL_SRC (
        set "_TOOL_FULLPATH=%%a"
        echo !_TOOL_FULLPATH! | findstr /i /c:"%TOOL_DIR%" >nul
        if errorlevel 1 (
            set "_TOOL_SRC=%%a"
        )
    )
)
if defined _TOOL_SRC (
    echo [INFO] 从 PATH 发现 !_TOOL_NAME!，正在复制到集中目录...
    copy "!_TOOL_SRC!" "%TOOL_DIR%\!_TOOL_NAME!" >nul 2>&1
    if not errorlevel 1 (
        echo [INFO] 已复制 !_TOOL_NAME! 到 %TOOL_DIR%
    ) else (
        echo [WARN] 复制 !_TOOL_NAME! 失败，请手动将文件放入 %TOOL_DIR%
    )
) else (
    echo [WARN] 未在 PATH 中找到 !_TOOL_NAME!，请手动将其放入 %TOOL_DIR%
)
goto :eof

:migrate_deno
if exist "%TOOL_DIR%\deno.exe" (
    echo [INFO] deno.exe 已存在于集中目录，跳过。
    goto :eof
)
set "_DENO_LEGACY=%APPDATA%\4K Video YouDownSet\deps\deno\deno-v2.8.3\deno.exe"
if exist "!_DENO_LEGACY!" (
    echo [INFO] 从旧依赖目录发现 deno.exe，正在复制到集中目录...
    copy "!_DENO_LEGACY!" "%TOOL_DIR%\deno.exe" >nul 2>&1
    if not errorlevel 1 (
        echo [INFO] 已复制 deno.exe 到 %TOOL_DIR%
        goto :eof
    )
    echo [WARN] 复制 deno.exe 失败，将继续尝试从 PATH 或 winget 获取。
)
call :migrate_tool deno.exe
goto :eof
:migrate_done

:: ========================================================
:: Deno 环境检测（yt-dlp 优先使用 Deno 作为 JS runtime）
:: ========================================================
if exist "%TOOL_DIR%\deno.exe" (
    "%TOOL_DIR%\deno.exe" --version >nul 2>&1
    if %ERRORLEVEL%==0 (
        for /f "tokens=*" %%v in ('"%TOOL_DIR%\deno.exe" --version 2^>nul') do (
            echo [INFO] 已检测到集中目录 Deno: %%v
            goto :deno_ok
        )
    )
)

where deno >nul 2>&1
if %ERRORLEVEL%==0 (
    for /f "tokens=*" %%v in ('deno --version 2^>nul') do (
        echo [INFO] 已检测到 Deno: %%v
        goto :deno_ok
    )
)

echo [INFO] 未检测到 Deno，尝试通过 winget 安装...
where winget >nul 2>&1
if %ERRORLEVEL%==0 (
    echo [INFO] 正在使用 winget 安装 Deno...
    winget install --id DenoLand.Deno -e --silent --disable-interactivity --accept-package-agreements --accept-source-agreements
    if %ERRORLEVEL%==0 (
        :: winget 安装后刷新 PATH（Deno 默认安装到 %USERPROFILE%\.deno\bin）
        set "PATH=%USERPROFILE%\.deno\bin;%PATH%"
        where deno >nul 2>&1
        if %ERRORLEVEL%==0 (
            echo [INFO] Deno 安装成功，已加入 PATH。
            call :migrate_tool deno.exe
        ) else (
            echo [WARN] Deno 安装成功，但当前会话未找到 deno，请重启终端或手动将其加入 PATH。
        )
    ) else (
        echo [WARN] Deno 安装失败，yt-dlp 将回退使用 Node.js 作为 JS runtime。
    )
) else (
    echo [INFO] 未检测到 winget，跳过 Deno 自动安装。yt-dlp 将回退使用 Node.js。
    echo [INFO] 如需手动安装 Deno，请访问 https://deno.land 或使用 PowerShell: irm https://deno.land/install.ps1 ^| iex
)
:deno_ok

:: ========================================================
:: 启动应用
:: ========================================================
start http://127.0.0.1:18080
java -jar target\videodown-0.1.0.jar
pause
