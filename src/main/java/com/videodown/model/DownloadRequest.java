package com.videodown.model;

public class DownloadRequest {
    private String url;
    private String resolution;
    private String saveDir;
    private String platform;
    private String title;
    private String uploader;
    private String uploaderUrl;
    private String subtitleLanguage;
    private String transcodeFormat;
    private Long durationSeconds;
    private boolean gpuAcceleration;
    private boolean downloadThumbnail;
    private boolean noPlaylist;

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getResolution() {
        return resolution;
    }

    public void setResolution(String resolution) {
        this.resolution = resolution;
    }

    public String getSaveDir() {
        return saveDir;
    }

    public void setSaveDir(String saveDir) {
        this.saveDir = saveDir;
    }

    public String getPlatform() {
        return platform;
    }

    public void setPlatform(String platform) {
        this.platform = platform;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getUploader() {
        return uploader;
    }

    public void setUploader(String uploader) {
        this.uploader = uploader;
    }

    public String getUploaderUrl() {
        return uploaderUrl;
    }

    public void setUploaderUrl(String uploaderUrl) {
        this.uploaderUrl = uploaderUrl;
    }

    public String getSubtitleLanguage() {
        return subtitleLanguage;
    }

    public void setSubtitleLanguage(String subtitleLanguage) {
        this.subtitleLanguage = subtitleLanguage;
    }

    public String getTranscodeFormat() {
        return transcodeFormat;
    }

    public void setTranscodeFormat(String transcodeFormat) {
        this.transcodeFormat = transcodeFormat;
    }

    public Long getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(Long durationSeconds) {
        this.durationSeconds = durationSeconds;
    }

    public boolean isGpuAcceleration() {
        return gpuAcceleration;
    }

    public void setGpuAcceleration(boolean gpuAcceleration) {
        this.gpuAcceleration = gpuAcceleration;
    }

    public boolean isDownloadThumbnail() {
        return downloadThumbnail;
    }

    public void setDownloadThumbnail(boolean downloadThumbnail) {
        this.downloadThumbnail = downloadThumbnail;
    }

    public boolean isNoPlaylist() {
        return noPlaylist;
    }

    public void setNoPlaylist(boolean noPlaylist) {
        this.noPlaylist = noPlaylist;
    }
}
