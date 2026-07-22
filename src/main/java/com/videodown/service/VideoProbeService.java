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
    private final SettingsService settingsService;

    @Value("${app.yt-dlp-command:yt-dlp}")
    private String ytDlpCommand;

    public VideoProbeService(CommandService commandService, PlatformService platformService, ObjectMapper objectMapper, SystemService systemService, SettingsService settingsService) {
        this.commandService = commandService;
        this.platformService = platformService;
        this.objectMapper = objectMapper;
        this.systemService = systemService;
        this.settingsService = settingsService;
    }

    public ProbeResult probe(String url) {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("URL 不能为空");
        }
        List<String> command = new ArrayList<String>();
        command.add(ytDlpCommand);
        command.add("--js-runtimes");
        command.add(systemService.resolveJsRuntimeArg());
        command.add("-J");
        command.add("--no-playlist");
        // 重试与限流缓解参数
        command.add("--retries");
        command.add("3");
        command.add("--extractor-retries");
        command.add("3");
        command.add("--sleep-requests");
        command.add("1.5");
        command.add("--no-warnings");
        addCookieArgs(command);
        command.add(url.trim());
        CommandService.CommandResult result = commandService.run(command, 120);
        if (result.getExitCode() != 0) {
            throw new IllegalArgumentException(friendlyErrorMessage(result));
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
        } catch (IllegalArgumentException e) {
            throw e;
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
                Integer width = intValue(format, "width");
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
                            formatLabel(width, height, fps, size), normalizedExt, width, height, fps, size));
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
            result.add(new FormatOption("best", "最高画质", "mp4", null, null, null, null));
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

    private String formatLabel(Integer width, Integer height, Double fps, Long size) {
        String resText;
        if (width != null && width > 0 && height != null && height > 0) {
            long pixels = (long) width.intValue() * height.intValue();
            if (pixels >= 16_588_800L) resText = "8K";
            else if (pixels >= 4_147_200L) resText = "4K";
            else if (pixels >= 1_843_200L) resText = "2K";
            else if (pixels >= 1_036_800L) resText = "1080P";
            else if (pixels >= 460_800L) resText = "720P";
            else if (pixels >= 204_960L) resText = "480P";
            else resText = height + "P";
        } else if (height != null && height > 0) {
            resText = height + "P";
        } else {
            resText = "?P";
        }
        String fpsText = fps == null || fps <= 0 ? "" : " " + Math.round(fps) + "FPS";
        String sizeText = size == null || size <= 0 ? "" : " - " + formatBytes(size.longValue());
        return resText + fpsText + sizeText;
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

    private String friendlyErrorMessage(CommandService.CommandResult result) {
        String raw = result.getError() == null ? result.getOutput() : result.getError() + "\n" + result.getOutput();
        if (raw == null) {
            return "解析失败: 未知错误";
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("sign in to confirm") || lower.contains("cookies-from-browser") || lower.contains("--cookies")) {
            return "YouTube 要求 Cookie 认证，系统已自动尝试使用当前浏览器的 Cookie，但可能需要更新浏览器中的 YouTube 登录状态，或手动导出 cookies.txt 文件到设置中使用。";
        }
        if (lower.contains("429") || lower.contains("too many requests")) {
            return "请求过于频繁，YouTube 暂时限制了访问 (HTTP 429)。请稍等 1~2 分钟后再试，或尝试在设置中配置 cookies 文件。";
        }
        if (lower.contains("403") || lower.contains("forbidden")) {
            return "YouTube 拒绝了访问请求 (HTTP 403)。该视频可能已被限制或下架，请稍后再试。";
        }
        if (lower.contains("unable to download") && lower.contains("webpage")) {
            return "无法获取视频页面信息，可能是网络问题或 YouTube 限流。请稍后重试。";
        }
        if (lower.contains("no title found")) {
            return "无法获取视频标题，该视频可能已被删除、设为私密或地区受限。";
        }
        if (lower.contains("private video") || lower.contains("video unavailable")) {
            return "该视频不可用，可能已被设为私密或已删除。";
        }
        return "解析失败: " + firstUsefulLine(result);
    }

    private void addCookieArgs(List<String> command) {
        com.videodown.model.AppSettings settings = settingsService.getSettings();
        String cookiesFile = settings.getCookiesFile();
        if (cookiesFile != null && !cookiesFile.trim().isEmpty()) {
            command.add("--cookies");
            command.add(cookiesFile.trim());
            return;
        }
        String cookiesFromBrowser = settings.getCookiesFromBrowser();
        if (cookiesFromBrowser != null && !cookiesFromBrowser.trim().isEmpty()) {
            command.add("--cookies-from-browser");
            command.add(cookiesFromBrowser.trim());
            return;
        }
        // 未手动配置时，自动检测系统中已安装的浏览器
        String detected = systemService.autoDetectBrowser();
        if (detected != null) {
            command.add("--cookies-from-browser");
            command.add(detected);
        }
    }
}
