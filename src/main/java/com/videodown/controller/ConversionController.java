package com.videodown.controller;

import com.videodown.model.ConversionRequest;
import com.videodown.model.ConversionTask;
import com.videodown.service.ConversionService;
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
@RequestMapping("/api/conversions")
public class ConversionController {
    private final ConversionService conversionService;

    public ConversionController(ConversionService conversionService) {
        this.conversionService = conversionService;
    }

    @GetMapping
    public List<ConversionTask> list() {
        return conversionService.list();
    }

    @PostMapping
    public List<ConversionTask> create(@RequestBody ConversionRequest request) {
        return conversionService.create(request);
    }

    @PostMapping("/start")
    public List<ConversionTask> start(@RequestParam(value = "outputFormat", required = false) String outputFormat) {
        return conversionService.startAll(outputFormat);
    }

    @PostMapping("/{id}/start")
    public ConversionTask startOne(@PathVariable String id,
                                   @RequestParam(value = "outputFormat", required = false) String outputFormat) {
        return conversionService.start(id, outputFormat);
    }

    @GetMapping("/{id}/events")
    public SseEmitter events(@PathVariable String id) {
        return conversionService.events(id);
    }

    @PostMapping("/{id}/cancel")
    public ConversionTask cancel(@PathVariable String id) {
        return conversionService.cancel(id);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id,
                       @RequestParam(value = "deleteFile", defaultValue = "false") boolean deleteFile) {
        conversionService.delete(id, deleteFile);
    }
}
