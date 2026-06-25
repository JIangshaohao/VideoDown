package com.videodown.model;

import java.util.ArrayList;
import java.util.List;

public class DirectoryInfo {
    private String name;
    private String path;
    private long totalSpaceBytes;
    private long usableSpaceBytes;
    private List<FileEntry> subdirectories = new ArrayList<FileEntry>();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public long getTotalSpaceBytes() {
        return totalSpaceBytes;
    }

    public void setTotalSpaceBytes(long totalSpaceBytes) {
        this.totalSpaceBytes = totalSpaceBytes;
    }

    public long getUsableSpaceBytes() {
        return usableSpaceBytes;
    }

    public void setUsableSpaceBytes(long usableSpaceBytes) {
        this.usableSpaceBytes = usableSpaceBytes;
    }

    public List<FileEntry> getSubdirectories() {
        return subdirectories;
    }

    public void setSubdirectories(List<FileEntry> subdirectories) {
        this.subdirectories = subdirectories;
    }
}
