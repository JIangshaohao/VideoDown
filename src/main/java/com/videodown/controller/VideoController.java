package com.videodown.controller;

import com.videodown.model.ProbeRequest;
import com.videodown.model.ProbeResult;
import com.videodown.model.VideoRecord;
import com.videodown.service.VideoRecordService;
import com.videodown.service.VideoProbeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/videos")
public class VideoController {
    private final VideoProbeService videoProbeService;
    private final VideoRecordService videoRecordService;

    public VideoController(VideoProbeService videoProbeService, VideoRecordService videoRecordService) {
        this.videoProbeService = videoProbeService;
        this.videoRecordService = videoRecordService;
    }

    @PostMapping("/probe")
    public ProbeResult probe(@RequestBody ProbeRequest request) {
        return videoProbeService.probe(request.getUrl());
    }

    @GetMapping("/records")
    public List<VideoRecord> records(@RequestParam(value = "platform", required = false) String platform,
                                     @RequestParam(value = "q", required = false) String query) {
        return videoRecordService.list(platform, query);
    }
}
