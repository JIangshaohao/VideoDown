package com.videodown.service;

import com.videodown.model.VideoRecord;
import com.videodown.repo.AppRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class VideoRecordService {
    private final AppRepository repository;
    private final PlatformService platformService;

    public VideoRecordService(AppRepository repository, PlatformService platformService) {
        this.repository = repository;
        this.platformService = platformService;
    }

    public List<VideoRecord> list(String platform, String query) {
        if (query != null && !query.trim().isEmpty()) {
            return repository.searchVideoRecords(query.trim());
        }
        if (platform == null || platform.trim().isEmpty()) {
            return repository.listVideoRecords();
        }
        return repository.listVideoRecordsByPlatform(platformService.normalize(platform));
    }
}
