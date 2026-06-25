package com.videodown.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DownloadListResponse {
    private List<DownloadTask> items;
    private long total;
    private int page;
    private int pageSize;
    private int totalPages;
    private Map<String, Long> counts = new LinkedHashMap<String, Long>();

    public List<DownloadTask> getItems() {
        return items;
    }

    public void setItems(List<DownloadTask> items) {
        this.items = items;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = page;
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize;
    }

    public int getTotalPages() {
        return totalPages;
    }

    public void setTotalPages(int totalPages) {
        this.totalPages = totalPages;
    }

    public Map<String, Long> getCounts() {
        return counts;
    }

    public void setCounts(Map<String, Long> counts) {
        this.counts = counts;
    }
}
