package com.videodown.controller;

import com.videodown.model.CreateDirectoryRequest;
import com.videodown.model.DirectoryPickRequest;
import com.videodown.model.DirectoryInfo;
import com.videodown.model.FileEntry;
import com.videodown.model.FileOpenRequest;
import com.videodown.model.FilePickRequest;
import com.videodown.service.FileBrowseService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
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

    @PostMapping("/open-file")
    public void openFile(@RequestBody FileOpenRequest request) {
        fileBrowseService.openFile(request.getPath());
    }

    @GetMapping("/media")
    public ResponseEntity<Resource> media(@RequestParam("path") String path,
                                          @RequestHeader(value = "Range", required = false) String range) throws IOException {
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
        long fileLength = file.length();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        if (range != null && range.startsWith("bytes=") && fileLength > 0L) {
            long[] bounds = parseRange(range, fileLength);
            long start = bounds[0];
            long end = bounds[1];
            long contentLength = end - start + 1L;
            headers.set(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + fileLength);
            return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .headers(headers)
                    .contentType(mediaType)
                    .contentLength(contentLength)
                    .body(new RangeResource(file, start, contentLength));
        }
        return ResponseEntity.ok()
                .headers(headers)
                .contentType(mediaType)
                .contentLength(fileLength)
                .body(new FileSystemResource(file));
    }

    private long[] parseRange(String range, long fileLength) {
        String spec = range.substring("bytes=".length()).split(",", 2)[0].trim();
        String[] parts = spec.split("-", 2);
        long start;
        long end;
        if (parts[0].isEmpty()) {
            long suffixLength = parseLong(parts.length > 1 ? parts[1] : "", fileLength);
            start = Math.max(0L, fileLength - suffixLength);
            end = fileLength - 1L;
        } else {
            start = parseLong(parts[0], 0L);
            end = parts.length > 1 && !parts[1].isEmpty() ? parseLong(parts[1], fileLength - 1L) : fileLength - 1L;
        }
        start = Math.max(0L, Math.min(start, fileLength - 1L));
        end = Math.max(start, Math.min(end, fileLength - 1L));
        return new long[]{start, end};
    }

    private long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static class RangeResource extends InputStreamResource {
        private final long contentLength;

        RangeResource(File file, long start, long contentLength) throws IOException {
            super(new LimitedInputStream(file, start, contentLength));
            this.contentLength = contentLength;
        }

        @Override
        public long contentLength() {
            return contentLength;
        }
    }

    private static class LimitedInputStream extends FilterInputStream {
        private long remaining;

        LimitedInputStream(File file, long start, long length) throws IOException {
            super(new FileInputStream(file));
            long skipped = 0L;
            while (skipped < start) {
                long next = in.skip(start - skipped);
                if (next <= 0L) {
                    break;
                }
                skipped += next;
            }
            this.remaining = length;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0L) {
                return -1;
            }
            int value = super.read();
            if (value >= 0) {
                remaining--;
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0L) {
                return -1;
            }
            int count = super.read(b, off, (int) Math.min(len, remaining));
            if (count > 0) {
                remaining -= count;
            }
            return count;
        }
    }
}
