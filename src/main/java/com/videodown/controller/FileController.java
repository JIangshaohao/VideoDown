package com.videodown.controller;

import com.videodown.model.CreateDirectoryRequest;
import com.videodown.model.DirectoryPickRequest;
import com.videodown.model.DirectoryInfo;
import com.videodown.model.FileEntry;
import com.videodown.model.FileOpenRequest;
import com.videodown.model.FilePickRequest;
import com.videodown.service.FileBrowseService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

@RestController
@RequestMapping("/api/files")
public class FileController {
    private final FileBrowseService fileBrowseService;

    public FileController(FileBrowseService fileBrowseService) {
        this.fileBrowseService = fileBrowseService;
    }

    @GetMapping("/browse")
    public List<FileEntry> browse(@RequestParam(value = "path", required = false) String path) {
        return fileBrowseService.browse(path);
    }

    @GetMapping("/info")
    public DirectoryInfo info(@RequestParam("path") String path) {
        return fileBrowseService.info(path);
    }

    @PostMapping("/directory")
    public DirectoryInfo createDirectory(@RequestBody CreateDirectoryRequest request) {
        return fileBrowseService.createDirectory(request.getParentPath(), request.getName());
    }

    @PostMapping("/pick-directory")
    public DirectoryInfo pickDirectory(@RequestBody(required = false) DirectoryPickRequest request) {
        return fileBrowseService.pickDirectory(request == null ? null : request.getPath());
    }

    @PostMapping("/pick-files")
    public List<FileEntry> pickFiles(@RequestBody(required = false) FilePickRequest request) {
        return fileBrowseService.pickFiles(request == null ? null : request.getInputFormat());
    }

    @PostMapping("/open-location")
    public void openLocation(@RequestBody FileOpenRequest request) {
        fileBrowseService.openLocation(request.getPath());
    }

    @GetMapping("/media")
    public ResponseEntity<Resource> media(@RequestParam("path") String path) {
        File file = new File(path);
        if (!file.exists() || !file.isFile()) {
            throw new IllegalArgumentException("媒体文件不存在: " + path);
        }
        MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
        try {
            String contentType = Files.probeContentType(file.toPath());
            if (contentType != null && !contentType.trim().isEmpty()) {
                mediaType = MediaType.parseMediaType(contentType);
            }
        } catch (Exception ignored) {
            // Fall back to octet-stream when the OS cannot identify the file type.
        }
        return ResponseEntity.ok()
                .contentType(mediaType)
                .contentLength(file.length())
                .body(new FileSystemResource(file));
    }
}
