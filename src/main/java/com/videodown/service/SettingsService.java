package com.videodown.service;

import com.videodown.model.AppSettings;
import com.videodown.repo.AppRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;

@Service
public class SettingsService {
    private final AppRepository repository;

    @Value("${app.max-concurrency-limit:3}")
    private int maxConcurrencyLimit;

    public SettingsService(AppRepository repository) {
        this.repository = repository;
    }

    public AppSettings getSettings() {
        AppSettings settings = repository.loadSettings();
        normalize(settings);
        return settings;
    }

    public AppSettings saveSettings(AppSettings settings) {
        normalize(settings);
        repository.saveSettings(settings);
        return settings;
    }

    private void normalize(AppSettings settings) {
        if (settings.getDownloadDir() == null || settings.getDownloadDir().trim().isEmpty()) {
            settings.setDownloadDir(new File("downloads").getAbsolutePath());
        }
        if (settings.getDefaultResolution() == null || settings.getDefaultResolution().trim().isEmpty()) {
            settings.setDefaultResolution("best");
        }
        if (settings.getMaxConcurrency() < 1) {
            settings.setMaxConcurrency(1);
        }
        if (settings.getMaxConcurrency() > maxConcurrencyLimit) {
            settings.setMaxConcurrency(maxConcurrencyLimit);
        }
    }
}
