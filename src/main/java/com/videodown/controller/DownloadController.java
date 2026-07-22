package com.videodown.controller;

import com.videodown.model.DownloadListResponse;
import com.videodown.model.DownloadRequest;
import com.videodown.model.DownloadTask;
import com.videodown.service.DownloadService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/downloads")
public class DownloadController {
    private final DownloadService downloadService;

    public DownloadController(DownloadService downloadService) {
        this.downloadService = downloadService;
    }

    @GetMapping
    public Object list(@RequestParam(value = "statusGroup", required = false) String statusGroup,
                       @RequestParam(value = "q", required = false) String query,
                       @RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        if (statusGroup == null && query == null && page == null && pageSize == null) {
            return downloadService.list();
        }
        return downloadService.list(statusGroup, query, page, pageSize);
    }

    @PostMapping
    public List<DownloadTask> create(@RequestBody DownloadRequest request) {
        return downloadService.createBatch(request);
    }

    @GetMapping("/{id}/events")
    public SseEmitter events(@PathVariable String id) {
        return downloadService.events(id);
    }

    @PostMapping("/{id}/cancel")
    public DownloadTask pause(@PathVariable String id) {
        return downloadService.pause(id);
    }

    @PostMapping("/{id}/resume")
    public DownloadTask resume(@PathVariable String id) {
        return downloadService.resume(id);
    }

    @PostMapping("/{id}/retry")
    public DownloadTask retry(@PathVariable String id) {
        return downloadService.retry(id);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id,
                       @RequestParam(value = "deleteFile", defaultValue = "false") boolean deleteFile) {
        downloadService.delete(id, deleteFile);
    }
}
