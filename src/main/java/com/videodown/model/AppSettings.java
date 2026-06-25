package com.videodown.model;

public class AppSettings {
    private String downloadDir;
    private String defaultResolution;
    private int maxConcurrency;
    private boolean noPlaylist;
    private boolean downloadThumbnail;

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
}
