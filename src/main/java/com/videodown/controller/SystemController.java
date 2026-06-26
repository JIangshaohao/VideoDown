package com.videodown.controller;

import com.videodown.model.DependencyUpdateResult;
import com.videodown.model.SystemStatus;
import com.videodown.service.SystemService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/system")
public class SystemController {
    private final SystemService systemService;

    public SystemController(SystemService systemService) {
        this.systemService = systemService;
    }

    @GetMapping("/status")
    public SystemStatus status() {
        return systemService.status();
    }

    @PostMapping("/update-dependencies")
    public DependencyUpdateResult updateDependencies() {
        return systemService.updateDependencies();
    }
}
