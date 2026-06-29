package com.videodown.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.videodown.model.FormatOption;
import com.videodown.model.ProbeResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Service
public class VideoProbeService {
    private final CommandService commandService;
    private final PlatformService platformService;
    private final ObjectMapper objectMapper;
    private final SystemService systemService;

    @Value("${app.yt-dlp-command:yt-dlp}")
    private String ytDlpCommand;

    public VideoProbeService(CommandService commandService, PlatformService platformService, ObjectMapper objectMapper, SystemService systemService) {
        this.commandService = commandService;
        this.platformService = platformService;
        this.objectMapper = objectMapper;
        this.systemService = systemService;
    }

    public ProbeResult probe(String url) {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("URL 不能为空");
        }
        CommandService.CommandResult result = commandService.run(Arrays.asList(ytDlpCommand, "--js-runtimes", systemService.resolveJsRuntimeArg(), "-J", "--no-playlist", url.trim()), 90);
        if (result.getExitCode() != 0) {
            throw new IllegalArgumentException("解析失败: " + firstUsefulLine(result));
        }
        try {
            JsonNode root = objectMapper.readTree(extractJson(result.getOutput()));
            ProbeResult probe = new ProbeResult();
            probe.setUrl(url.trim());
            String extractor = text(root, "extractor_key");
            if (extractor == null) {
                extractor = text(root, "extractor");
            }
            probe.setPlatform(platformService.normalize(extractor == null ? platformService.fromUrl(url) : extractor));
            probe.setTitle(text(root, "title"));
            probe.setThumbnail(text(root, "thumbnail"));
            probe.setUploader(text(root, "uploader"));
            probe.setUploaderUrl(firstText(root, "uploader_url", "channel_url", "creator_url"));
            probe.setDurationSeconds(longValue(root, "duration"));
            probe.setResolutions(extractResolutions(root));
            probe.setFormats(extractFormats(root));
            probe.setSubtitles(extractSubtitles(root));
            return probe;
        } catch (Exception e) {
            throw new IllegalArgumentException("解析 yt-dlp 输出失败: " + e.getMessage());
        }
    }

    private List<String> extractResolutions(JsonNode root) {
        TreeSet<Integer> heights = new TreeSet<Integer>(Collections.reverseOrder());
        JsonNode formats = root.get("formats");
        if (formats != null && formats.isArray()) {
            for (JsonNode format : formats) {
                JsonNode height = format.get("height");
                if (height != null && height.isInt() && height.asInt() > 0) {
                    heights.add(height.asInt());
                }
            }
        }
        List<String> result = new ArrayList<String>();
        result.add("best");
        for (Integer height : heights) {
            result.add(height + "p");
        }
        return result;
    }

    private List<FormatOption> extractFormats(JsonNode root) {
        Map<String, FormatOption> byKey = new LinkedHashMap<String, FormatOption>();
        JsonNode formats = root.get("formats");
        if (formats != null && formats.isArray()) {
            for (JsonNode format : formats) {
                String extension = text(format, "ext");
                Integer height = intValue(format, "height");
                if (extension == null || height == null || height <= 0) {
                    continue;
                }
                String normalizedExt = extension.toLowerCase(Locale.ROOT);
                if (!"mp4".equals(normalizedExt) && !"webm".equals(normalizedExt)) {
                    continue;
                }
                Double fps = doubleValue(format, "fps");
                Long size = longValue(format, "filesize");
                if (size == null || size <= 0) {
                    size = longValue(format, "filesize_approx");
                }
                String key = normalizedExt + ":" + height;
                FormatOption current = byKey.get(key);
                if (current == null || betterFormat(size, fps, current)) {
                    byKey.put(key, new FormatOption("format:" + normalizedExt + ":" + height,
                            formatLabel(height, fps, size), normalizedExt, height, fps, size));
                }
            }
        }
        List<FormatOption> result = new ArrayList<FormatOption>(byKey.values());
        Collections.sort(result, (a, b) -> {
            int extCompare = extRank(a.getExtension()) - extRank(b.getExtension());
            if (extCompare != 0) return extCompare;
            return Integer.compare(valueOrZero(b.getHeight()), valueOrZero(a.getHeight()));
        });
        if (result.isEmpty()) {
            result.add(new FormatOption("best", "最高画质", "mp4", null, null, null));
        }
        return result;
    }

    private List<String> extractSubtitles(JsonNode root) {
        Set<String> languages = new HashSet<String>();
        collectSubtitleLanguages(root.get("subtitles"), languages);
        collectSubtitleLanguages(root.get("automatic_captions"), languages);
        List<String> result = new ArrayList<String>(languages);
        Collections.sort(result);
        return result;
    }

    private void collectSubtitleLanguages(JsonNode node, Set<String> languages) {
        if (node == null || !node.isObject()) {
            return;
        }
        node.fieldNames().forEachRemaining(name -> {
            if (name != null && !name.trim().isEmpty()) {
                languages.add(name.trim());
            }
        });
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = text(node, field);
            if (value != null && !value.trim().isEmpty()) {
                return value;
            }
        }
        return null;
    }

    private Integer intValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || !value.isNumber() ? null : value.asInt();
    }

    private Long longValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || !value.isNumber() ? null : value.asLong();
    }

    private Double doubleValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || !value.isNumber() ? null : value.asDouble();
    }

    private boolean betterFormat(Long size, Double fps, FormatOption current) {
        long nextSize = size == null ? 0L : size.longValue();
        long currentSize = current.getFileSizeBytes() == null ? 0L : current.getFileSizeBytes().longValue();
        if (nextSize != currentSize) {
            return nextSize > currentSize;
        }
        double nextFps = fps == null ? 0D : fps.doubleValue();
        double currentFps = current.getFps() == null ? 0D : current.getFps().doubleValue();
        return nextFps > currentFps;
    }

    private String formatLabel(Integer height, Double fps, Long size) {
        String fpsText = fps == null || fps <= 0 ? "" : " " + Math.round(fps) + "FPS";
        String sizeText = size == null || size <= 0 ? "" : " - " + formatBytes(size.longValue());
        return height + "P" + fpsText + sizeText;
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes;
        String[] units = {"KB", "MB", "GB"};
        int index = -1;
        while (value >= 1024D && index < units.length - 1) {
            value = value / 1024D;
            index++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[index]);
    }

    private int extRank(String extension) {
        return "mp4".equals(extension) ? 0 : 1;
    }

    private int valueOrZero(Integer value) {
        return value == null ? 0 : value.intValue();
    }

    private String extractJson(String output) {
        int start = output.indexOf('{');
        int end = output.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return output.substring(start, end + 1);
        }
        return output;
    }

    private String firstUsefulLine(CommandService.CommandResult result) {
        String text = result.getError() == null ? result.getOutput() : result.getError() + "\n" + result.getOutput();
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            if (line != null && !line.trim().isEmpty()) {
                return line.trim();
            }
        }
        return "未知错误";
    }
}
