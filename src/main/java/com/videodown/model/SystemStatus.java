package com.videodown.model;

public class SystemStatus {
    private String javaVersion;
    private ToolStatus ytDlp;
    private ToolStatus ffmpeg;
    private ToolStatus deno;
    private String jsRuntime;

    public String getJavaVersion() {
        return javaVersion;
    }

    public void setJavaVersion(String javaVersion) {
        this.javaVersion = javaVersion;
    }

    public ToolStatus getYtDlp() {
        return ytDlp;
    }

    public void setYtDlp(ToolStatus ytDlp) {
        this.ytDlp = ytDlp;
    }

    public ToolStatus getFfmpeg() {
        return ffmpeg;
    }

    public void setFfmpeg(ToolStatus ffmpeg) {
        this.ffmpeg = ffmpeg;
    }

    public ToolStatus getDeno() {
        return deno;
    }

    public void setDeno(ToolStatus deno) {
        this.deno = deno;
    }

    public String getJsRuntime() {
        return jsRuntime;
    }

    public void setJsRuntime(String jsRuntime) {
        this.jsRuntime = jsRuntime;
    }
}
