package com.videodown.model;

public class AppSettings {
    private String downloadDir;
    private String defaultResolution;
    private int maxConcurrency;
    private int maxConcurrencyLimit;
    private int recommendedConcurrency;
    private boolean noPlaylist;
    private boolean downloadThumbnail;
    private String cookiesFile;
    private String cookiesFromBrowser;

    public String getDownloadDir() {
        return downloadDir;
    }

    public void setDownloadDir(String downloadDir) {
        this.downloadDir = downloadDir;
    }

    public String getDefaultResolution() {
        return defaultResolution;
    }

    public void setDefaultResolution(String defaultResolution) {
        this.defaultResolution = defaultResolution;
    }

    public int getMaxConcurrency() {
        return maxConcurrency;
    }

    public void setMaxConcurrency(int maxConcurrency) {
        this.maxConcurrency = maxConcurrency;
    }

    public int getMaxConcurrencyLimit() {
        return maxConcurrencyLimit;
    }

    public void setMaxConcurrencyLimit(int maxConcurrencyLimit) {
        this.maxConcurrencyLimit = maxConcurrencyLimit;
    }

    public int getRecommendedConcurrency() {
        return recommendedConcurrency;
    }

    public void setRecommendedConcurrency(int recommendedConcurrency) {
        this.recommendedConcurrency = recommendedConcurrency;
    }

    public boolean isNoPlaylist() {
        return noPlaylist;
    }

    public void setNoPlaylist(boolean noPlaylist) {
        this.noPlaylist = noPlaylist;
    }

    public boolean isDownloadThumbnail() {
        return downloadThumbnail;
    }

    public void setDownloadThumbnail(boolean downloadThumbnail) {
        this.downloadThumbnail = downloadThumbnail;
    }

    public String getCookiesFile() {
        return cookiesFile;
    }

    public void setCookiesFile(String cookiesFile) {
        this.cookiesFile = cookiesFile;
    }

    public String getCookiesFromBrowser() {
        return cookiesFromBrowser;
    }

    public void setCookiesFromBrowser(String cookiesFromBrowser) {
        this.cookiesFromBrowser = cookiesFromBrowser;
    }
}
