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
        int limit = Math.max(1, maxConcurrencyLimit);
        int recommended = recommendedConcurrency(limit);
        if (settings.getMaxConcurrency() < 1) {
            settings.setMaxConcurrency(recommended);
        }
        if (settings.getMaxConcurrency() > limit) {
            settings.setMaxConcurrency(limit);
        }
        settings.setMaxConcurrencyLimit(limit);
        settings.setRecommendedConcurrency(recommended);
        if (settings.getCookiesFile() == null) {
            settings.setCookiesFile("");
        }
        if (settings.getCookiesFromBrowser() == null) {
            settings.setCookiesFromBrowser("");
        }
    }

    private int recommendedConcurrency(int limit) {
        int processors = Runtime.getRuntime().availableProcessors();
        int recommended = Math.max(1, processors / 2);
        return Math.max(1, Math.min(limit, recommended));
    }
}
