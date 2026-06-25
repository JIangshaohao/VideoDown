package com.videodown.model;

public class FormatOption {
    private String value;
    private String label;
    private String extension;
    private Integer height;
    private Double fps;
    private Long fileSizeBytes;

    public FormatOption() {
    }

    public FormatOption(String value, String label, String extension, Integer height, Double fps, Long fileSizeBytes) {
        this.value = value;
        this.label = label;
        this.extension = extension;
        this.height = height;
        this.fps = fps;
        this.fileSizeBytes = fileSizeBytes;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getExtension() {
        return extension;
    }

    public void setExtension(String extension) {
        this.extension = extension;
    }

    public Integer getHeight() {
        return height;
    }

    public void setHeight(Integer height) {
        this.height = height;
    }

    public Double getFps() {
        return fps;
    }

    public void setFps(Double fps) {
        this.fps = fps;
    }

    public Long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public void setFileSizeBytes(Long fileSizeBytes) {
        this.fileSizeBytes = fileSizeBytes;
    }
}
