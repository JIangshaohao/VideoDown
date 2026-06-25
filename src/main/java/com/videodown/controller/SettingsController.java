package com.videodown.controller;

import com.videodown.model.AppSettings;
import com.videodown.service.DownloadService;
import com.videodown.service.SettingsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {
    private final SettingsService settingsService;
    private final DownloadService downloadService;

    public SettingsController(SettingsService settingsService, DownloadService downloadService) {
        this.settingsService = settingsService;
        this.downloadService = downloadService;
    }

    @GetMapping
    public AppSettings get() {
        return settingsService.getSettings();
    }

    @PutMapping
    public AppSettings save(@RequestBody AppSettings settings) {
        AppSettings saved = settingsService.saveSettings(settings);
        downloadService.schedule();
        return saved;
    }
}
