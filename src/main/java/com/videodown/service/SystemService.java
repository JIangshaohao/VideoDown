package com.videodown.service;

import com.videodown.model.SystemStatus;
import com.videodown.model.DependencyUpdateResult;
import com.videodown.model.ToolStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.annotation.PostConstruct;

@Service
public class SystemService {
    private final CommandService commandService;

    @Value("${app.yt-dlp-command:yt-dlp}")
    private String ytDlpCommand;

    @Value("${app.ffmpeg-command:ffmpeg}")
    private String ffmpegCommand;

    @Value("${app.ffprobe-command:ffprobe}")
    private String ffprobeCommand;

    @Value("${app.deno-command:E:/WorkSoft/yt-dlp/deno.exe}")
    private String denoCommand;

    @Value("${app.js-runtime:node}")
    private String nodeJsRuntime;

    /** 缓存 Deno 检测结果，避免每次调用都探测 */
    private volatile boolean denoAvailable = false;
    private volatile String denoRuntimeCommand = null;
    private volatile String cachedJsRuntimeArg = null;

    /** 缓存自动检测到的浏览器名称 */
    private volatile String autoDetectedBrowser = null;

    public SystemService(CommandService commandService) {
        this.commandService = commandService;
    }

    @PostConstruct
    public void detectRuntimes() {
        denoRuntimeCommand = resolveDenoCommand(true);
        denoAvailable = denoRuntimeCommand != null;
        cachedJsRuntimeArg = buildJsRuntimeArg();
    }

    /**
     * 返回 yt-dlp 的 --js-runtimes 参数值。
     * Deno 优先；若不可用则回退到 Node.js。
     */
    public String resolveJsRuntimeArg() {
        if (cachedJsRuntimeArg != null) {
            return cachedJsRuntimeArg;
        }
        cachedJsRuntimeArg = buildJsRuntimeArg();
        return cachedJsRuntimeArg;
    }

    public boolean isDenoAvailable() {
        return denoAvailable;
    }

    /**
     * 自动检测系统中已安装的浏览器，用于 --cookies-from-browser。
     * 检测顺序：Edge / Chrome / Firefox / Brave / Opera
     * 结果会缓存，仅首次调用时检查文件系统。
     *
     * @return 浏览器名称（edge / chrome / firefox / brave / opera），未检测到时返回 null
     */
    public String autoDetectBrowser() {
        if (autoDetectedBrowser != null) {
            return autoDetectedBrowser.isEmpty() ? null : autoDetectedBrowser;
        }
        // 常见 Windows 浏览器安装路径，按推荐顺序检测
        String[][] checks = {
            {"edge",   "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe"},
            {"edge",   "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe"},
            {"chrome", "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe"},
            {"chrome", "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe"},
            {"firefox", "C:\\Program Files\\Mozilla Firefox\\firefox.exe"},
            {"firefox", "C:\\Program Files (x86)\\Mozilla Firefox\\firefox.exe"},
            {"brave",  "C:\\Program Files\\BraveSoftware\\Brave-Browser\\Application\\brave.exe"},
            {"opera",  "C:\\Program Files\\Opera\\launcher.exe"},
        };
        for (String[] check : checks) {
            if (Files.exists(Paths.get(check[1]))) {
                autoDetectedBrowser = check[0];
                return check[0];
            }
        }
        // 兜底：通过 PATH 查找浏览器命令行
        String[][] pathChecks = {
            {"edge",   "msedge.exe"},
            {"chrome", "chrome.exe"},
            {"firefox", "firefox.exe"},
        };
        for (String[] check : pathChecks) {
            String found = findCommandOnPath(check[1]);
            if (found != null) {
                autoDetectedBrowser = check[0];
                return check[0];
            }
        }
        autoDetectedBrowser = "";
        return null;
    }

    private String resolveDenoCommand(boolean allowMigration) {
        String configured = normalizeCommand(denoCommand);
        if (isCommandAvailable(configured)) {
            return configured;
        }
        if (allowMigration && copyLegacyDenoToManagedPath()) {
            if (isCommandAvailable(configured)) {
                return configured;
            }
        }
        String pathCommand = findCommandOnPath("deno.exe");
        if (pathCommand != null && isCommandAvailable(pathCommand)) {
            if (allowMigration && copyToManagedPath(pathCommand)) {
                if (isCommandAvailable(configured)) {
                    return configured;
                }
            }
            return pathCommand;
        }
        if (isCommandAvailable("deno")) {
            return "deno";
        }
        return null;
    }

    private String buildJsRuntimeArg() {
        if (denoAvailable && denoRuntimeCommand != null) {
            if ("deno".equalsIgnoreCase(denoRuntimeCommand)) {
                return "deno";
            }
            return "deno:" + denoRuntimeCommand;
        }
        if (denoAvailable) {
            return "deno";
        }
        return "node:" + nodeJsRuntime;
    }

    public SystemStatus status() {
        SystemStatus status = new SystemStatus();
        status.setJavaVersion(System.getProperty("java.version"));
        status.setYtDlp(checkTool(ytDlpCommand, "--version"));
        status.setFfmpeg(checkTool(ffmpegCommand, "-version"));
        status.setDeno(checkTool(denoRuntimeCommand == null ? denoCommand : denoRuntimeCommand, "--version"));
        status.setJsRuntime(resolveJsRuntimeArg());
        return status;
    }

    public DependencyUpdateResult updateDependencies() {
        StringBuilder log = new StringBuilder();
        DependencyUpdateResult update = new DependencyUpdateResult();
        update.setBeforeStatus(statusLine(status()));

        updateYtDlp(log);
        updateFfmpeg(log);
        updateDeno(log);

        detectRuntimes();
        update.setAfterStatus(statusLine(status()));
        update.setLog(log.toString());
        return update;
    }

    private void updateYtDlp(StringBuilder log) {
        log.append("== yt-dlp ==").append(System.lineSeparator());

        // 记录更新前版本
        String beforeVersion = getCurrentVersion(ytDlpCommand);
        log.append("当前版本: ").append(beforeVersion == null ? "未知" : beforeVersion).append(System.lineSeparator());

        // 第一步：yt-dlp -U 自更新
        CommandService.CommandResult first = commandService.run(Arrays.asList(ytDlpCommand, "-U"), 180);
        String output = cleanCommandOutput(joinOutput(first));
        boolean selfUpdateSuccess = first.getExitCode() == 0 && !isRateLimitMessage(output) && !isUpdateFailedMessage(output);

        if (selfUpdateSuccess) {
            String afterVersion = getCurrentVersion(ytDlpCommand);
            log.append("yt-dlp -U 执行成功").append(System.lineSeparator());
            if (afterVersion != null && !afterVersion.equals(beforeVersion)) {
                log.append("更新后版本: ").append(afterVersion).append(System.lineSeparator());
            } else {
                log.append("版本未变化 (").append(afterVersion == null ? "未知" : afterVersion).append(")，可能已是最新或未实际更新").append(System.lineSeparator());
            }
            if (!output.trim().isEmpty()) {
                log.append(output.trim()).append(System.lineSeparator());
            }
            syncToolBinary(ytDlpCommand, log);
            // 如果版本未变化，继续尝试 winget 确保更新
            if (afterVersion != null && afterVersion.equals(beforeVersion)) {
                log.append("自更新未检测到版本变化，尝试通过 winget 继续更新...").append(System.lineSeparator());
                tryWingetUpdateYtDlp(log, beforeVersion);
            }
        } else {
            // 第一步失败，进入 winget 降级策略
            if (isRateLimitMessage(output)) {
                log.append("yt-dlp 自动更新遇到 GitHub API 限流 (HTTP 403)，尝试通过 winget 降级更新...").append(System.lineSeparator());
            } else if (isUpdateFailedMessage(output)) {
                log.append("yt-dlp 自更新失败，尝试通过 winget 降级更新...").append(System.lineSeparator());
            } else {
                log.append("yt-dlp -U 退出码: ").append(first.getExitCode()).append("，尝试通过 winget 降级更新...").append(System.lineSeparator());
            }
            if (!output.trim().isEmpty()) {
                log.append(output.trim()).append(System.lineSeparator());
            }
            tryWingetUpdateYtDlp(log, beforeVersion);
        }

        // 第三步：如果版本仍未变化，尝试从 GitHub 直接下载最新版
        String afterAll = getCurrentVersion(ytDlpCommand);
        if (beforeVersion != null && afterAll != null && beforeVersion.equals(afterAll)) {
            log.append("尝试从 GitHub 直接下载最新版 yt-dlp...").append(System.lineSeparator());
            tryDirectDownloadYtDlp(log);
            String afterDirect = getCurrentVersion(ytDlpCommand);
            if (afterDirect != null && !afterDirect.equals(beforeVersion)) {
                log.append("GitHub 直链下载成功，版本: ").append(afterDirect).append(System.lineSeparator());
                syncToolBinary(ytDlpCommand, log);
            } else {
                log.append("GitHub 直链下载后版本: ").append(afterDirect == null ? "未知" : afterDirect)
                   .append("，请手动下载 https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe 并替换到 ").append(ytDlpCommand).append(System.lineSeparator());
            }
        }

        log.append(System.lineSeparator());
    }

    private void tryWingetUpdateYtDlp(StringBuilder log, String beforeVersion) {
        CommandService.CommandResult wingetCheck = commandService.run(Arrays.asList("winget", "--version"), 10);
        if (wingetCheck.getExitCode() != 0) {
            log.append("未检测到 winget，无法降级更新。请稍后重试或手动执行 'yt-dlp -U'。").append(System.lineSeparator());
            return;
        }

        // 尝试 winget upgrade
        CommandService.CommandResult wingetUpdate = commandService.run(Arrays.asList(
                "winget", "upgrade", "--id", "yt-dlp.yt-dlp", "-e",
                "--silent", "--disable-interactivity",
                "--accept-package-agreements", "--accept-source-agreements"), 300);
        String wingetOutput = cleanCommandOutput(joinOutput(wingetUpdate));
        boolean noUpgrade = isNoUpgradeMessage(wingetOutput);

        if (noUpgrade) {
            log.append("winget 未发现可升级版本，尝试 winget install --force 强制重装...").append(System.lineSeparator());
            // winget 说没有升级，但版本可能过旧，尝试强制重装
            CommandService.CommandResult forceInstall = commandService.run(Arrays.asList(
                    "winget", "install", "--id", "yt-dlp.yt-dlp", "-e",
                    "--force",
                    "--silent", "--disable-interactivity",
                    "--accept-package-agreements", "--accept-source-agreements"), 300);
            String forceOutput = cleanCommandOutput(joinOutput(forceInstall));
            log.append("force install exitCode: ").append(forceInstall.getExitCode()).append(System.lineSeparator());
            if (forceInstall.getExitCode() == 0 || isAlreadyInstalledMessage(forceOutput)) {
                syncToolBinary(ytDlpCommand, log);
            } else {
                log.append("winget 强制重装失败").append(System.lineSeparator());
            }
            if (!forceOutput.trim().isEmpty()) {
                log.append(forceOutput.trim()).append(System.lineSeparator());
            }
        } else if (wingetUpdate.getExitCode() == 0) {
            log.append("winget upgrade 成功").append(System.lineSeparator());
            syncToolBinary(ytDlpCommand, log);
            if (!wingetOutput.trim().isEmpty()) {
                log.append(wingetOutput.trim()).append(System.lineSeparator());
            }
        } else {
            // winget upgrade 失败
            boolean notInstalled = isPackageNotInstalledMessage(wingetOutput);
            if (notInstalled) {
                log.append("winget 未发现已安装的 yt-dlp，尝试通过 winget install 安装...").append(System.lineSeparator());
            } else {
                log.append("winget upgrade 失败，尝试 winget install --force...").append(System.lineSeparator());
            }
            if (!wingetOutput.trim().isEmpty()) {
                log.append(wingetOutput.trim()).append(System.lineSeparator());
            }
            CommandService.CommandResult wingetInstall = commandService.run(Arrays.asList(
                    "winget", "install", "--id", "yt-dlp.yt-dlp", "-e",
                    "--force",
                    "--silent", "--disable-interactivity",
                    "--accept-package-agreements", "--accept-source-agreements"), 300);
            String installOutput = cleanCommandOutput(joinOutput(wingetInstall));
            log.append("install exitCode: ").append(wingetInstall.getExitCode()).append(System.lineSeparator());
            if (wingetInstall.getExitCode() == 0 || isAlreadyInstalledMessage(installOutput)) {
                syncToolBinary(ytDlpCommand, log);
            } else {
                log.append("yt-dlp winget 安装/修复失败，请手动执行 'yt-dlp -U' 或通过 winget 更新。").append(System.lineSeparator());
            }
            if (!installOutput.trim().isEmpty()) {
                log.append(installOutput.trim()).append(System.lineSeparator());
            }
        }

        // 最终版本检查
        String afterVersion = getCurrentVersion(ytDlpCommand);
        if (afterVersion != null) {
            if (!afterVersion.equals(beforeVersion)) {
                log.append("最终版本: ").append(afterVersion).append(" (更新成功)").append(System.lineSeparator());
            } else {
                log.append("最终版本: ").append(afterVersion).append(" (未变化，可能已是最新或更新未生效)").append(System.lineSeparator());
            }
        }
    }

    private void tryDirectDownloadYtDlp(StringBuilder log) {
        String targetPath = ytDlpCommand;
        if (targetPath == null || targetPath.trim().isEmpty()) {
            log.append("未配置 yt-dlp 路径，无法直接下载。").append(System.lineSeparator());
            return;
        }
        try {
            Path targetDir = Paths.get(targetPath).getParent();
            if (targetDir != null && !Files.exists(targetDir)) {
                Files.createDirectories(targetDir);
            }
        } catch (IOException e) {
            log.append("创建目标目录失败: ").append(e.getMessage()).append(System.lineSeparator());
        }

        String url = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe";
        log.append("下载地址: ").append(url).append(System.lineSeparator());
        log.append("保存路径: ").append(targetPath).append(System.lineSeparator());

        // 优先使用 curl.exe (Windows 10+ 自带)
        CommandService.CommandResult curlResult = commandService.run(Arrays.asList(
                "curl.exe", "-L", "--connect-timeout", "30", "--max-time", "120",
                "-o", targetPath, url), 180);
        if (curlResult.getExitCode() == 0) {
            log.append("curl 下载成功").append(System.lineSeparator());
            return;
        }

        log.append("curl 下载失败 (exitCode: ").append(curlResult.getExitCode()).append(")，尝试 PowerShell Invoke-WebRequest...").append(System.lineSeparator());
        String curlError = cleanCommandOutput(joinOutput(curlResult));
        if (!curlError.trim().isEmpty()) {
            log.append(curlError.trim()).append(System.lineSeparator());
        }

        // 兜底：PowerShell Invoke-WebRequest
        String psCommand = "[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; "
                + "Invoke-WebRequest -UseBasicParsing -Uri '" + url + "' -OutFile '" + targetPath + "'";
        CommandService.CommandResult psResult = commandService.run(Arrays.asList(
                "powershell.exe", "-Command", psCommand),
                180);
        if (psResult.getExitCode() == 0) {
            log.append("PowerShell 下载成功").append(System.lineSeparator());
        } else {
            log.append("PowerShell 下载失败 (exitCode: ").append(psResult.getExitCode()).append(")").append(System.lineSeparator());
            String psError = cleanCommandOutput(joinOutput(psResult));
            if (!psError.trim().isEmpty()) {
                log.append(psError.trim()).append(System.lineSeparator());
            }
        }
    }

    private String getCurrentVersion(String command) {
        if (command == null || command.trim().isEmpty()) {
            return null;
        }
        CommandService.CommandResult result = commandService.run(Arrays.asList(command, "--version"), 10);
        if (result.getExitCode() != 0 || result.getOutput() == null) {
            return null;
        }
        String[] lines = result.getOutput().split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return null;
    }

    private boolean isUpdateFailedMessage(String output) {
        if (output == null) {
            return false;
        }
        String normalized = output.toLowerCase(Locale.ROOT);
        return normalized.contains("unable to obtain") ||
                normalized.contains("update failed") ||
                normalized.contains("could not find") ||
                normalized.contains("network is unreachable") ||
                normalized.contains("connection timed out");
    }

    private void updateDeno(StringBuilder log) {
        log.append("== Deno ==").append(System.lineSeparator());
        String runtime = resolveDenoCommand(true);
        if (runtime != null) {
            CommandService.CommandResult upgrade = commandService.run(Arrays.asList(runtime, "upgrade"), 300);
            String output = cleanCommandOutput(joinOutput(upgrade));
            log.append("exitCode: ").append(upgrade.getExitCode()).append(System.lineSeparator());
            if (upgrade.getExitCode() != 0) {
                log.append("Deno 自更新失败，尝试通过 winget 更新或安装。").append(System.lineSeparator());
                updateDenoWithWinget(log);
            } else if (!output.trim().isEmpty()) {
                log.append(output.trim()).append(System.lineSeparator());
            }
            syncToolBinary(denoCommand, log);
        } else {
            log.append("未检测到 Deno，尝试通过 winget 安装。").append(System.lineSeparator());
            updateDenoWithWinget(log);
        }
        denoRuntimeCommand = resolveDenoCommand(true);
        denoAvailable = denoRuntimeCommand != null;
        cachedJsRuntimeArg = buildJsRuntimeArg();
        log.append(System.lineSeparator());
    }

    private void updateDenoWithWinget(StringBuilder log) {
        CommandService.CommandResult wingetCheck = commandService.run(Arrays.asList("winget", "--version"), 10);
        if (wingetCheck.getExitCode() != 0) {
            log.append("未检测到 winget，已跳过 Deno 自动安装/升级。").append(System.lineSeparator());
            return;
        }
        CommandService.CommandResult wingetUpdate = commandService.run(Arrays.asList(
                "winget", "upgrade", "--id", "DenoLand.Deno", "-e",
                "--silent", "--disable-interactivity",
                "--accept-package-agreements", "--accept-source-agreements"), 300);
        String output = cleanCommandOutput(joinOutput(wingetUpdate));
        boolean noUpgrade = isNoUpgradeMessage(output);
        if (wingetUpdate.getExitCode() != 0 && !noUpgrade) {
            CommandService.CommandResult wingetInstall = commandService.run(Arrays.asList(
                    "winget", "install", "--id", "DenoLand.Deno", "-e",
                    "--silent", "--disable-interactivity",
                    "--accept-package-agreements", "--accept-source-agreements"), 300);
            output = output + System.lineSeparator() + cleanCommandOutput(joinOutput(wingetInstall));
            log.append("exitCode: ").append(wingetInstall.getExitCode()).append(System.lineSeparator());
        } else {
            log.append("exitCode: ").append(noUpgrade ? 0 : wingetUpdate.getExitCode()).append(System.lineSeparator());
        }
        if (noUpgrade) {
            log.append("Deno 已是最新版本 (winget 未发现可升级版本)。").append(System.lineSeparator());
        }
        syncToolBinary(denoCommand, log);
        if (!output.trim().isEmpty()) {
            log.append(output.trim()).append(System.lineSeparator());
        }
    }

    private void updateFfmpeg(StringBuilder log) {
        log.append("== ffmpeg ==").append(System.lineSeparator());
        CommandService.CommandResult wingetCheck = commandService.run(Arrays.asList("winget", "--version"), 10);
        if (wingetCheck.getExitCode() != 0) {
            log.append("未检测到 winget，已跳过 ffmpeg 自动升级。请手动更新 FFmpeg。").append(System.lineSeparator());
            log.append(System.lineSeparator());
            return;
        }
        CommandService.CommandResult ffmpeg = commandService.run(Arrays.asList(
                "winget", "upgrade", "--id", "Gyan.FFmpeg", "-e",
                "--silent", "--disable-interactivity",
                "--accept-package-agreements", "--accept-source-agreements"), 300);
        String output = cleanCommandOutput(joinOutput(ffmpeg));
        boolean noUpgrade = isNoUpgradeMessage(output);
        log.append("exitCode: ").append(noUpgrade ? 0 : ffmpeg.getExitCode()).append(System.lineSeparator());
        if (noUpgrade) {
            log.append("FFmpeg 已是最新版本，无需升级。").append(System.lineSeparator());
        } else if (ffmpeg.getExitCode() != 0) {
            if (isPackageNotInstalledMessage(output)) {
                log.append("winget 未发现已安装的 FFmpeg，尝试通过 winget install 安装/修复...").append(System.lineSeparator());
                CommandService.CommandResult install = commandService.run(Arrays.asList(
                        "winget", "install", "--id", "Gyan.FFmpeg", "-e",
                        "--silent", "--disable-interactivity",
                        "--accept-package-agreements", "--accept-source-agreements"), 300);
                String installOutput = cleanCommandOutput(joinOutput(install));
                log.append("install exitCode: ").append(install.getExitCode()).append(System.lineSeparator());
                if (install.getExitCode() == 0 || isAlreadyInstalledMessage(installOutput)) {
                    syncToolBinary(ffmpegCommand, log);
                    syncToolBinary(ffprobeCommand, log);
                } else {
                    log.append("FFmpeg 安装/修复失败，请手动通过 winget 或官网更新。").append(System.lineSeparator());
                }
                if (!installOutput.trim().isEmpty()) {
                    output = output + System.lineSeparator() + installOutput;
                }
            } else {
                log.append("FFmpeg 升级失败，请手动通过 winget 或官网更新。").append(System.lineSeparator());
            }
        } else {
            syncToolBinary(ffmpegCommand, log);
            syncToolBinary(ffprobeCommand, log);
        }
        if (!output.trim().isEmpty()) {
            log.append(output.trim()).append(System.lineSeparator());
        }
        log.append(System.lineSeparator());
    }

    private boolean isRateLimitMessage(String output) {
        if (output == null) {
            return false;
        }
        String normalized = output.toLowerCase(Locale.ROOT);
        return normalized.contains("rate limit") ||
                normalized.contains("403") ||
                normalized.contains("rate_limit") ||
                normalized.contains("ratelimit");
    }

    private void appendRun(StringBuilder log, String name, CommandService.CommandResult result, boolean wingetFfmpeg) {
        String output = cleanCommandOutput(joinOutput(result));
        boolean noUpgrade = wingetFfmpeg && isNoUpgradeMessage(output);
        log.append("== ").append(name).append(" ==").append(System.lineSeparator());
        log.append("exitCode: ").append(noUpgrade ? 0 : result.getExitCode()).append(System.lineSeparator());
        if (noUpgrade) {
            log.append("FFmpeg 已是最新版本，未发现可升级版本。").append(System.lineSeparator());
        }
        if (output != null && !output.trim().isEmpty()) {
            log.append(output.trim()).append(System.lineSeparator());
        }
        log.append(System.lineSeparator());
    }

    private String joinOutput(CommandService.CommandResult result) {
        StringBuilder output = new StringBuilder();
        if (result.getOutput() != null && !result.getOutput().trim().isEmpty()) {
            output.append(result.getOutput()).append(System.lineSeparator());
        }
        if (result.getError() != null && !result.getError().trim().isEmpty()) {
            output.append(result.getError()).append(System.lineSeparator());
        }
        return output.toString();
    }

    private String cleanCommandOutput(String output) {
        if (output == null || output.trim().isEmpty()) {
            return "";
        }
        String normalized = output.replace('\r', '\n').replaceAll("\\u001B\\[[;?0-9]*[ -/]*[@-~]", "");
        String[] lines = normalized.split("\\n+");
        List<String> clean = new ArrayList<String>();
        for (String line : lines) {
            String trimmed = line.replaceAll("[\\p{Cntrl}&&[^\\t]]", "").trim();
            if (trimmed.isEmpty() || isProgressNoise(trimmed)) {
                continue;
            }
            clean.add(trimmed);
        }
        return String.join(System.lineSeparator(), clean);
    }

    private boolean isProgressNoise(String line) {
        if (line.matches("^[\\\\|/\\-]+$")) {
            return true;
        }
        return line.matches("^[█▓▒░■□#=\\-\\\\|/\\s.0-9%/A-Za-z]+$") &&
                (line.contains("%") || line.toLowerCase(Locale.ROOT).contains("kb") || line.toLowerCase(Locale.ROOT).contains("mb"));
    }

    private boolean isNoUpgradeMessage(String output) {
        if (output == null) {
            return false;
        }
        String normalized = output.toLowerCase(Locale.ROOT);
        return normalized.contains("no available upgrade") ||
                normalized.contains("no newer package") ||
                normalized.contains("no applicable update") ||
                normalized.contains("no available packages") ||
                output.contains("找不到可用的升级") ||
                output.contains("没有可用的升级") ||
                output.contains("没有可用的更新") ||
                output.contains("没有可用的较新的包版本") ||
                output.contains("已是最新") ||
                output.contains("已是最新版本");
    }

    private boolean isPackageNotInstalledMessage(String output) {
        if (output == null) {
            return false;
        }
        String normalized = output.toLowerCase(Locale.ROOT);
        return normalized.contains("no installed package found") ||
                normalized.contains("no installed package") ||
                output.contains("找不到与输入条件匹配的已安装程序包") ||
                output.contains("找不到已安装的程序包");
    }

    private boolean isAlreadyInstalledMessage(String output) {
        if (output == null) {
            return false;
        }
        String normalized = output.toLowerCase(Locale.ROOT);
        return normalized.contains("already installed") ||
                output.contains("已安装") ||
                output.contains("已存在");
    }

    private String statusLine(SystemStatus status) {
        return "Java " + status.getJavaVersion() + " | " +
                "yt-dlp " + toolText(status.getYtDlp()) + " | " +
                "ffmpeg " + toolText(status.getFfmpeg()) + " | " +
                "deno " + toolText(status.getDeno()) + " | " +
                "jsRuntime=" + status.getJsRuntime();
    }

    private String toolText(ToolStatus status) {
        if (status == null) {
            return "unknown";
        }
        return status.isAvailable() ? status.getVersion() : "不可用";
    }

    /**
     * 更新后将工具二进制文件同步到集中管理目录。
     * 如果配置的路径已在集中目录内，则无需操作；
     * 否则尝试从 PATH 中找到最新版本并复制到集中目录。
     */
    private void syncToolBinary(String configuredCommand, StringBuilder log) {
        try {
            Path configuredPath = Paths.get(configuredCommand);
            String fileName = configuredPath.getFileName().toString();
            Path managedDir = configuredPath.getParent();
            if (managedDir == null) {
                return;
            }
            if (!Files.exists(managedDir)) {
                Files.createDirectories(managedDir);
            }
            String managedDirNorm = managedDir.toRealPath().toString().toLowerCase(Locale.ROOT);

            // 用 where 命令搜索 PATH 中所有该工具的位置
            CommandService.CommandResult whereResult = commandService.run(
                    Arrays.asList("where", fileName), 10);
            if (whereResult.getExitCode() != 0 || whereResult.getOutput() == null) {
                return;
            }

            String[] lines = whereResult.getOutput().split("\\r?\\n");
            Path sourcePath = null;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                Path candidate = Paths.get(trimmed);
                String parentStr = candidate.getParent() == null ? ""
                        : candidate.getParent().toRealPath().toString().toLowerCase(Locale.ROOT);
                if (!parentStr.equals(managedDirNorm)) {
                    sourcePath = candidate;
                    break;
                }
            }

            if (sourcePath != null && Files.exists(sourcePath)) {
                Path target = managedDir.resolve(fileName);
                Files.copy(sourcePath, target, StandardCopyOption.REPLACE_EXISTING);
                log.append("[同步] 已将 ").append(fileName).append(" 同步到集中管理目录").append(System.lineSeparator());
            }
        } catch (IOException e) {
            log.append("[同步] 同步工具文件失败: ").append(e.getMessage()).append(System.lineSeparator());
        }
    }

    private boolean isCommandAvailable(String command) {
        if (command == null || command.trim().isEmpty()) {
            return false;
        }
        CommandService.CommandResult result = commandService.run(Arrays.asList(command, "--version"), 8);
        return result.getExitCode() == 0;
    }

    private String findCommandOnPath(String fileName) {
        CommandService.CommandResult whereResult = commandService.run(Arrays.asList("where", fileName), 8);
        if (whereResult.getExitCode() != 0 || whereResult.getOutput() == null) {
            return null;
        }
        String[] lines = whereResult.getOutput().split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return null;
    }

    private boolean copyLegacyDenoToManagedPath() {
        Path legacy = legacyDenoPath();
        return legacy != null && copyToManagedPath(legacy.toString());
    }

    private boolean copyToManagedPath(String source) {
        try {
            Path sourcePath = Paths.get(source);
            if (!Files.exists(sourcePath) || Files.isDirectory(sourcePath)) {
                return false;
            }
            Path target = Paths.get(denoCommand);
            Path parent = target.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            Files.copy(sourcePath, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private Path legacyDenoPath() {
        String userHome = System.getProperty("user.home");
        if (userHome == null || userHome.trim().isEmpty()) {
            return null;
        }
        Path base = Paths.get(userHome, "AppData", "Roaming", "4K Video YouDownSet", "deps", "deno");
        if (!Files.isDirectory(base)) {
            return null;
        }
        try {
            final List<Path> matches = new ArrayList<Path>();
            Files.walk(base, 3)
                    .filter(path -> "deno.exe".equalsIgnoreCase(path.getFileName().toString()))
                    .forEach(path -> matches.add(path));
            if (matches.isEmpty()) {
                return null;
            }
            matches.sort((a, b) -> Long.compare(fileModifiedTime(b), fileModifiedTime(a)));
            return matches.get(0);
        } catch (Exception ignored) {
            return null;
        }
    }

    private long fileModifiedTime(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private String normalizeCommand(String command) {
        return command == null || command.trim().isEmpty() ? null : command.trim();
    }

    private ToolStatus checkTool(String command, String versionArg) {
        ToolStatus status = new ToolStatus();
        if (command == null || command.trim().isEmpty()) {
            status.setAvailable(false);
            status.setError("未配置命令路径");
            return status;
        }
        CommandService.CommandResult result = commandService.run(Arrays.asList(command, versionArg), 10);
        if (result.getExitCode() == 0) {
            status.setAvailable(true);
            String[] lines = result.getOutput().split("\\r?\\n");
            status.setVersion(lines.length == 0 ? "available" : lines[0]);
        } else {
            status.setAvailable(false);
            status.setError(result.getError() == null ? result.getOutput() : result.getError());
        }
        return status;
    }
}
