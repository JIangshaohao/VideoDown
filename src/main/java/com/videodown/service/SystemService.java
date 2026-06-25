package com.videodown.service;

import com.videodown.model.SystemStatus;
import com.videodown.model.ToolStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Arrays;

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
