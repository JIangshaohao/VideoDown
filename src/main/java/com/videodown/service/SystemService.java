package com.videodown.service;

import com.videodown.model.SystemStatus;
import com.videodown.model.DependencyUpdateResult;
import com.videodown.model.ToolStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Service
public class SystemService {
    private final CommandService commandService;

    @Value("${app.yt-dlp-command:yt-dlp}")
    private String ytDlpCommand;

    @Value("${app.ffmpeg-command:ffmpeg}")
    private String ffmpegCommand;

    public SystemService(CommandService commandService) {
        this.commandService = commandService;
    }

    public SystemStatus status() {
        SystemStatus status = new SystemStatus();
        status.setJavaVersion(System.getProperty("java.version"));
        status.setYtDlp(checkTool(ytDlpCommand, "--version"));
        status.setFfmpeg(checkTool(ffmpegCommand, "-version"));
        return status;
    }

    public DependencyUpdateResult updateDependencies() {
        StringBuilder log = new StringBuilder();
        DependencyUpdateResult update = new DependencyUpdateResult();
        update.setBeforeStatus(statusLine(status()));

        appendRun(log, "yt-dlp", commandService.run(Arrays.asList(ytDlpCommand, "-U"), 180), false);
        CommandService.CommandResult winget = commandService.run(Arrays.asList("winget", "--version"), 10);
        if (winget.getExitCode() == 0) {
            CommandService.CommandResult ffmpeg = commandService.run(Arrays.asList(
                    "winget", "upgrade", "--id", "Gyan.FFmpeg", "-e",
                    "--silent", "--disable-interactivity",
                    "--accept-package-agreements", "--accept-source-agreements"), 300);
            appendRun(log, "ffmpeg", ffmpeg, true);
        } else {
            log.append("ffmpeg: 未检测到 winget，已跳过自动升级。请手动更新 FFmpeg 后刷新状态。").append(System.lineSeparator());
        }

        update.setAfterStatus(statusLine(status()));
        update.setLog(log.toString());
        return update;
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
                output.contains("找不到可用的升级") ||
                output.contains("没有可用的升级") ||
                output.contains("没有可用的更新") ||
                output.contains("没有可用的较新的包版本");
    }

    private String statusLine(SystemStatus status) {
        return "Java " + status.getJavaVersion() + " | " +
                "yt-dlp " + toolText(status.getYtDlp()) + " | " +
                "ffmpeg " + toolText(status.getFfmpeg());
    }

    private String toolText(ToolStatus status) {
        if (status == null) {
            return "unknown";
        }
        return status.isAvailable() ? status.getVersion() : "不可用";
    }

    private ToolStatus checkTool(String command, String versionArg) {
        ToolStatus status = new ToolStatus();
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
