package com.videodown.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.videodown.model.AppSettings;
import com.videodown.model.DownloadListResponse;
import com.videodown.model.DownloadRequest;
import com.videodown.model.DownloadTask;
import com.videodown.model.VideoRecord;
import com.videodown.repo.AppRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardCopyOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class DownloadService {
    private final AppRepository repository;
    private final SettingsService settingsService;
    private final PlatformService platformService;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Queue<String> pending = new ConcurrentLinkedQueue<String>();
    private final Map<String, Process> processes = new ConcurrentHashMap<String, Process>();
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>();
    private final Map<String, Long> lastProgressWriteAt = new ConcurrentHashMap<String, Long>();
    private final Map<String, Double> lastProgressValue = new ConcurrentHashMap<String, Double>();
    private final Map<String, Integer> detectedHeights = new ConcurrentHashMap<String, Integer>();
    private final Map<String, Integer> detectedWidths = new ConcurrentHashMap<String, Integer>();
    private final Map<String, Path> activeVideoDirs = new ConcurrentHashMap<String, Path>();
    private final Object schedulerLock = new Object();
    private static final Pattern DOWNLOAD_PROGRESS = Pattern.compile("\\[download\\]\\s+([0-9]+(?:\\.[0-9]+)?)%.*?(?: at\\s+(.+?))?(?: ETA\\s+([^\\s]+))?$");
    private static final int MAX_SAFE_NAME_LENGTH = 96;
    private int activeCount = 0;

    @Value("${app.yt-dlp-command:yt-dlp}")
    private String ytDlpCommand;

    @Value("${app.js-runtime:node}")
    private String jsRuntime;

    @Value("${app.ffprobe-command:ffprobe}")
    private String ffprobeCommand;

    private final CommandService commandService;
    private final ObjectMapper objectMapper;
    private final SystemService systemService;

    public DownloadService(AppRepository repository, SettingsService settingsService, PlatformService platformService,
                           CommandService commandService, ObjectMapper objectMapper, SystemService systemService) {
        this.repository = repository;
        this.settingsService = settingsService;
        this.platformService = platformService;
        this.commandService = commandService;
        this.objectMapper = objectMapper;
        this.systemService = systemService;
    }

    @PostConstruct
    public void init() {
        // Queued task execution is intentionally in-memory only. Old queued rows are
        // marked canceled during repository startup so a reboot never resumes a queue.
    }

    @PreDestroy
    public void shutdown() {
        for (Process process : processes.values()) {
            process.destroyForcibly();
        }
        executor.shutdownNow();
    }

    public DownloadTask create(DownloadRequest request) {
        return createSingle(request);
    }

    public List<DownloadTask> createBatch(DownloadRequest request) {
        if (request == null || request.isNoPlaylist()) {
            List<DownloadTask> tasks = new ArrayList<DownloadTask>();
            tasks.add(createSingle(request));
            return tasks;
        }
        List<DownloadRequest> playlistRequests = expandPlaylist(request);
        if (playlistRequests.isEmpty()) {
            playlistRequests.add(copyRequest(request, request.getUrl(), request.getTitle(), request.getPlatform(), request.getDurationSeconds()));
        }
        List<DownloadTask> tasks = new ArrayList<DownloadTask>();
        for (DownloadRequest item : playlistRequests) {
            item.setNoPlaylist(true);
            tasks.add(createSingle(item));
        }
        return tasks;
    }

    private DownloadTask createSingle(DownloadRequest request) {
        if (request.getUrl() == null || request.getUrl().trim().isEmpty()) {
            throw new IllegalArgumentException("URL 不能为空");
        }
        AppSettings settings = settingsService.getSettings();
        String saveDir = textOr(request.getSaveDir(), settings.getDownloadDir());
        String platform = textOr(request.getPlatform(), platformService.fromUrl(request.getUrl()));
        String title = textOr(request.getTitle(), "待解析标题");
        String uploader = textOr(request.getUploader(), null);
        String resolution = textOr(request.getResolution(), settings.getDefaultResolution());
        String transcodeFormat = normalizeTranscode(request.getTranscodeFormat());

        DownloadTask task = new DownloadTask();
        task.setId(UUID.randomUUID().toString());
        task.setUrl(request.getUrl().trim());
        task.setPlatform(platformService.normalize(platform));
        task.setTitle(title);
        task.setUploader(uploader);
        task.setUploaderUrl(textOr(request.getUploaderUrl(), null));
        task.setSelectedResolution(resolution);
        task.setStatus("queued");
        task.setProgressPercent(0);
        task.setSpeed("-");
        task.setEta("-");
        task.setSaveDir(saveDir);
        task.setSubtitleLanguage(normalizeSubtitle(request.getSubtitleLanguage()));
        task.setTranscodeFormat(transcodeFormat);
        task.setGpuAcceleration(request.isGpuAcceleration());
        task.setDownloadThumbnail(request.isDownloadThumbnail());
        task.setNoPlaylist(request.isNoPlaylist());
        task.setDurationSeconds(request.getDurationSeconds());
        task.setLog("");
        task.setCreatedAt(Instant.now());
        repository.insertTask(task);
        pending.add(task.getId());
        emit(task);
        schedule();
        return task;
    }

    public List<DownloadTask> list() {
        return hydrateFileInfo(repository.listTasks());
    }

    public DownloadListResponse list(String statusGroup, String query, Integer page, Integer pageSize) {
        int normalizedPageSize = pageSize == null ? 20 : Math.max(1, Math.min(500, pageSize.intValue()));
        int normalizedPage = page == null ? 1 : Math.max(1, page.intValue());
        String group = normalizeStatusGroup(statusGroup);
        long total = repository.countTasks(group, query);
        int totalPages = total <= 0 ? 1 : (int) Math.ceil(total / (double) normalizedPageSize);
        if (normalizedPage > totalPages) {
            normalizedPage = totalPages;
        }

        DownloadListResponse response = new DownloadListResponse();
        response.setItems(hydrateFileInfo(repository.listTasks(group, query, normalizedPage, normalizedPageSize)));
        response.setTotal(total);
        response.setPage(normalizedPage);
        response.setPageSize(normalizedPageSize);
        response.setTotalPages(totalPages);
        response.setCounts(repository.countTaskGroups(query));
        return response;
    }

    public DownloadTask pause(String id) {
        DownloadTask task = repository.findTask(id);
        if (task == null) {
            throw new IllegalArgumentException("任务不存在");
        }
        Process process = processes.get(id);
        if (process != null) {
            stopProcess(id);
        }
        pending.remove(id);
        DownloadTask latestTask = repository.findTask(id);
        if (latestTask != null) {
            task = latestTask;
        }
        if ("queued".equals(task.getStatus()) || "running".equals(task.getStatus())) {
            task.setStatus("paused");
            appendLog(task, "用户暂停任务（保留已下载进度，可继续）");
            repository.updateTask(task);
            emit(task);
        }
        return task;
    }

    public DownloadTask resume(String id) {
        DownloadTask task = repository.findTask(id);
        if (task == null) {
            throw new IllegalArgumentException("任务不存在");
        }
        if (!"paused".equals(task.getStatus())) {
            throw new IllegalArgumentException("只有已暂停的任务才能继续");
        }
        task.setStatus("queued");
        task.setFinishedAt(null);
        appendLog(task, "用户恢复任务，等待调度");
        repository.updateTask(task);
        pending.add(task.getId());
        emit(task);
        schedule();
        return task;
    }

    public DownloadTask retry(String id) {
        DownloadTask old = repository.findTask(id);
        if (old == null) {
            throw new IllegalArgumentException("任务不存在");
        }
        DownloadRequest request = new DownloadRequest();
        request.setUrl(old.getUrl());
        request.setResolution(old.getSelectedResolution());
        request.setSaveDir(old.getSaveDir());
        request.setPlatform(old.getPlatform());
        request.setTitle(old.getTitle());
        request.setUploader(old.getUploader());
        request.setUploaderUrl(old.getUploaderUrl());
        request.setSubtitleLanguage(old.getSubtitleLanguage());
        request.setTranscodeFormat(old.getTranscodeFormat());
        request.setDurationSeconds(old.getDurationSeconds());
        request.setGpuAcceleration(old.isGpuAcceleration());
        request.setDownloadThumbnail(old.isDownloadThumbnail());
        request.setNoPlaylist(old.isNoPlaylist());
        return create(request);
    }

    public void delete(String id, boolean deleteFile) {
        DownloadTask task = repository.findTask(id);
        if (task == null) {
            throw new IllegalArgumentException("任务不存在");
        }
        String status = task.getStatus();
        boolean needsProcessKill = "running".equals(status) || processes.containsKey(id);
        if (needsProcessKill) {
            stopProcess(id);
            DownloadTask latestTask = repository.findTask(id);
            if (latestTask != null) {
                task = latestTask;
            }
            task.setStatus("canceled");
            task.setFinishedAt(Instant.now());
            appendLog(task, "删除任务前自动取消运行中的任务");
            repository.updateTask(task);
            cleanupRunningArtifacts(task);
            emit(task);
        } else if ("paused".equals(status)) {
            // 暂停状态的任务删除时，清理已下载的 .part 等临时文件
            cleanupRunningArtifacts(task);
        }
        pending.remove(id);
        if (deleteFile && hasOutputReference(task)) {
            deleteOutputFile(task);
        }
        repository.deleteTask(id);
    }

    public SseEmitter events(String id) {
        SseEmitter emitter = new SseEmitter(0L);
        CopyOnWriteArrayList<SseEmitter> list = emitters.computeIfAbsent(id, key -> new CopyOnWriteArrayList<SseEmitter>());
        list.add(emitter);
        emitter.onCompletion(() -> list.remove(emitter));
        emitter.onTimeout(() -> list.remove(emitter));
        emitter.onError(error -> list.remove(emitter));
        DownloadTask task = repository.findTask(id);
        if (task != null) {
            send(emitter, task);
        }
        return emitter;
    }

    public void schedule() {
        synchronized (schedulerLock) {
            int max = settingsService.getSettings().getMaxConcurrency();
            while (activeCount < max) {
                String id = pending.poll();
                if (id == null) {
                    break;
                }
                DownloadTask task = repository.findTask(id);
                if (task == null || !"queued".equals(task.getStatus())) {
                    continue;
                }
                activeCount++;
                executor.submit(() -> {
                    try {
                        runTask(id);
                    } finally {
                        synchronized (schedulerLock) {
                            activeCount--;
                        }
                        schedule();
                    }
                });
            }
        }
    }

    private void runTask(String id) {
        DownloadTask task = repository.findTask(id);
        if (task == null) {
            return;
        }
        task.setStatus("running");
        appendLog(task, "开始下载");
        repository.updateTask(task);
        emit(task);

        File platformDir = new File(task.getSaveDir(), platformService.safeFolderName(task.getPlatform()));
        if (!platformDir.exists() && !platformDir.mkdirs()) {
            fail(task, "无法创建保存目录: " + platformDir.getAbsolutePath());
            return;
        }

        File coverDir = new File(platformDir, "cover");
        if (!coverDir.exists() && !coverDir.mkdirs()) {
            fail(task, "无法创建封面目录: " + coverDir.getAbsolutePath());
            return;
        }
        File videoDir = task.isDownloadThumbnail() ? uniqueVideoDirectory(platformDir, task.getTitle()) : platformDir;
        if (!videoDir.exists() && !videoDir.mkdirs()) {
            fail(task, "无法创建视频目录: " + videoDir.getAbsolutePath());
            return;
        }
        activeVideoDirs.put(task.getId(), videoDir.toPath());

        List<String> command = buildCommand(task, videoDir, coverDir);
        appendLog(task, "执行命令: " + printable(command));
        repository.updateTask(task);
        emit(task);

        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            builder.environment().put("PYTHONIOENCODING", "utf-8");
            process = builder.start();
            processes.put(task.getId(), process);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    handleOutputLine(task, line);
                }
            }
            int exitCode = process.waitFor();
            processes.remove(task.getId());
            DownloadTask latest = repository.findTask(task.getId());
            if (latest == null || "canceled".equals(latest.getStatus()) || "paused".equals(latest.getStatus())) {
                return;
            }
            if (exitCode == 0) {
                task = latest;
                task = ensureResolutionPrefix(task);
                hydrateFileInfo(task);
                locateCoverPath(task);
                copyCoverToVideoFolder(task);
                task.setStatus("completed");
                task.setProgressPercent(100);
                task.setSpeed("-");
                task.setEta("-");
                task.setFinishedAt(Instant.now());
                appendLog(task, "下载完成");
                repository.updateTask(task);
                repository.recordCompletedVideo(task);
                emit(task);
            } else {
                fail(repository.findTask(task.getId()), "yt-dlp 退出码: " + exitCode);
            }
        } catch (Exception e) {
            if (process != null) {
                process.destroyForcibly();
            }
            fail(repository.findTask(task.getId()), e.getMessage());
        } finally {
            processes.remove(task.getId());
            lastProgressWriteAt.remove(task.getId());
            lastProgressValue.remove(task.getId());
            detectedHeights.remove(task.getId());
            detectedWidths.remove(task.getId());
            activeVideoDirs.remove(task.getId());
        }
    }

    private List<String> buildCommand(DownloadTask task, File videoDir, File coverDir) {
        List<String> command = new ArrayList<String>();
        command.add(ytDlpCommand);
        command.add("--js-runtimes");
        command.add(systemService.resolveJsRuntimeArg());
        command.add("--newline");
        command.add("--progress");
        command.add("--no-color");
        command.add("--windows-filenames");
        // 重试与限流缓解参数
        command.add("--retries");
        command.add("5");
        command.add("--fragment-retries");
        command.add("5");
        command.add("--extractor-retries");
        command.add("3");
        command.add("--sleep-requests");
        command.add("1.5");
        addCookieArgs(command);
        // 明确禁止覆盖已有文件；同名文件将由 outputTemplate 的任务随机后缀 + yt-dlp 自动序号区分
        command.add("--no-overwrites");
        command.add("--merge-output-format");
        command.add(mergeOutputFormat(task));
        command.add("--progress-template");
        command.add("download:PROGRESS|%(progress._percent_str)s|%(progress._speed_str)s|%(progress._eta_str)s");
        command.add("--print");
        command.add("after_move:FILE:%(filepath)s");
        command.add("--print");
        command.add("after_move:HEIGHT:%(height)s");
        command.add("--print");
        command.add("after_move:WIDTH:%(width)s");
        command.add("--write-thumbnail");
        command.add("--convert-thumbnails");
        command.add("jpg");
        if (coverDir != null) {
            command.add("-P");
            command.add("thumbnail:" + coverDir.getAbsolutePath());
        }
        addPostProcessing(command, task);
        addSubtitleOptions(command, task);
        if (task.isNoPlaylist()) {
            command.add("--no-playlist");
        } else {
            command.add("--yes-playlist");
        }
        command.add("-f");
        command.add(formatSelector(task.getSelectedResolution()));
        command.add("-P");
        command.add(videoDir.getAbsolutePath());
        command.add("-o");
        command.add(outputTemplate(task));
        command.add(task.getUrl());
        return command;
    }

    private String outputTemplate(DownloadTask task) {
        return "%(upload_date)s - %(title)s-" + randomSuffix(task) + " [%(id)s].%(ext)s";
    }

    // 用任务 UUID 派生 3 位数字后缀，保证同一视频的不同下载任务生成不同文件名，避免覆盖。
    // 即便极端情况下后缀碰撞（1/900 概率），yt-dlp 的 --no-overwrites 会自动追加序号区分。
    private String randomSuffix(DownloadTask task) {
        String id = task == null ? UUID.randomUUID().toString() : task.getId();
        long hash = id == null ? System.nanoTime() : id.hashCode();
        int value = (int) (Math.abs(hash) % 900L) + 100;
        return String.valueOf(value);
    }

    private File uniqueVideoDirectory(File platformDir, String title) {
        String base = safeName(title == null || title.trim().isEmpty() ? "video" : title);
        File candidate = new File(platformDir, base);
        if (!candidate.exists()) {
            return candidate;
        }
        for (int i = 0; i < 24; i++) {
            File next = new File(platformDir, base + "-" + threeDigitId());
            if (!next.exists()) {
                return next;
            }
        }
        return new File(platformDir, base + "-" + System.currentTimeMillis());
    }

    private String threeDigitId() {
        return String.valueOf(100 + (int) (Math.random() * 900));
    }

    private String safeName(String value) {
        String cleaned = value == null ? "video" : value.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        cleaned = cleaned.replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) {
            cleaned = "video";
        }
        if (cleaned.length() > MAX_SAFE_NAME_LENGTH) {
            cleaned = cleaned.substring(0, MAX_SAFE_NAME_LENGTH).trim();
        }
        while (cleaned.endsWith(".") || cleaned.endsWith(" ")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        return cleaned.isEmpty() ? "video" : cleaned;
    }

    private List<DownloadRequest> expandPlaylist(DownloadRequest request) {
        List<DownloadRequest> items = new ArrayList<DownloadRequest>();
        if (request == null || request.getUrl() == null || request.getUrl().trim().isEmpty()) {
            return items;
        }
        List<String> expandCmd = new ArrayList<String>();
        expandCmd.add(ytDlpCommand);
        expandCmd.add("--js-runtimes");
        expandCmd.add(systemService.resolveJsRuntimeArg());
        expandCmd.add("-J");
        expandCmd.add("--flat-playlist");
        expandCmd.add("--yes-playlist");
        expandCmd.add("--retries");
        expandCmd.add("3");
        expandCmd.add("--extractor-retries");
        expandCmd.add("3");
        expandCmd.add("--sleep-requests");
        expandCmd.add("1.5");
        addCookieArgs(expandCmd);
        expandCmd.add(request.getUrl().trim());
        CommandService.CommandResult result = commandService.run(expandCmd, 120);
        if (result.getExitCode() != 0) {
            return items;
        }
        try {
            JsonNode root = objectMapper.readTree(extractJson(result.getOutput()));
            JsonNode entries = root.get("entries");
            if (entries == null || !entries.isArray()) {
                return items;
            }
            for (JsonNode entry : entries) {
                String itemUrl = firstText(entry, "webpage_url", "url");
                if (itemUrl == null || itemUrl.trim().isEmpty()) {
                    continue;
                }
                if (!itemUrl.startsWith("http://") && !itemUrl.startsWith("https://")) {
                    String webpageUrlBase = text(root, "webpage_url");
                    if (webpageUrlBase != null && webpageUrlBase.contains("youtube.com")) {
                        itemUrl = "https://www.youtube.com/watch?v=" + itemUrl;
                    }
                }
                if (!itemUrl.startsWith("http://") && !itemUrl.startsWith("https://")) {
                    continue;
                }
                String platform = text(entry, "extractor_key");
                if (platform == null) {
                    platform = text(root, "extractor_key");
                }
                items.add(copyRequest(request, itemUrl, text(entry, "title"), platform, longValue(entry, "duration")));
            }
        } catch (Exception ignored) {
            return new ArrayList<DownloadRequest>();
        }
        return items;
    }

    private DownloadRequest copyRequest(DownloadRequest source, String url, String title, String platform, Long durationSeconds) {
        DownloadRequest copy = new DownloadRequest();
        copy.setUrl(textOr(url, source.getUrl()));
        copy.setResolution(source.getResolution());
        copy.setSaveDir(source.getSaveDir());
        copy.setPlatform(textOr(platform, source.getPlatform()));
        copy.setTitle(textOr(title, source.getTitle()));
        copy.setUploader(source.getUploader());
        copy.setUploaderUrl(source.getUploaderUrl());
        copy.setSubtitleLanguage(source.getSubtitleLanguage());
        copy.setTranscodeFormat(source.getTranscodeFormat());
        copy.setDurationSeconds(durationSeconds == null ? source.getDurationSeconds() : durationSeconds);
        copy.setGpuAcceleration(source.isGpuAcceleration());
        copy.setDownloadThumbnail(source.isDownloadThumbnail());
        copy.setNoPlaylist(source.isNoPlaylist());
        return copy;
    }

    private String extractJson(String output) {
        if (output == null) {
            return "";
        }
        int start = output.indexOf('{');
        int end = output.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return output.substring(start, end + 1);
        }
        return output;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = text(node, field);
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    private Long longValue(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || !value.isNumber() ? null : Long.valueOf(value.asLong());
    }

    private String formatSelector(String resolution) {
        if (resolution == null || resolution.trim().isEmpty() || "best".equalsIgnoreCase(resolution.trim())) {
            return "bv*+ba[ext=m4a]/bv*+ba/b";
        }
        String trimmed = resolution.trim();
        if (trimmed.startsWith("format:")) {
            String[] parts = trimmed.split(":");
            if (parts.length >= 3) {
                String extension = parts[1].toLowerCase(Locale.ROOT);
                try {
                    int height = Integer.parseInt(parts[2]);
                    if ("mp4".equals(extension) || "webm".equals(extension)) {
                        String preferredAudio = "mp4".equals(extension) ? "+ba[ext=m4a]" : "+ba";
                        return "bv*[ext=" + extension + "][height=" + height + "]" + preferredAudio + "/bv*[ext=" + extension + "][height=" + height + "]+ba/b[ext=" + extension + "][height=" + height + "]/" +
                                "bv*[height=" + height + "]+ba/b[height=" + height + "]/" +
                                "bv*[ext=" + extension + "][height<=" + height + "]" + preferredAudio + "/bv*[ext=" + extension + "][height<=" + height + "]+ba/b[ext=" + extension + "][height<=" + height + "]/" +
                                "bv*[height<=" + height + "]+ba/b[height<=" + height + "]/bv*+ba/b";
                    }
                    return heightSelector(height);
                } catch (NumberFormatException ignored) {
                    return "bv*+ba[ext=m4a]/bv*+ba/b";
                }
            }
        }
        String normalized = resolution.toLowerCase(Locale.ROOT).replace("p", "").trim();
        try {
            int height = Integer.parseInt(normalized);
            return heightSelector(height);
        } catch (NumberFormatException ignored) {
            return "bv*+ba[ext=m4a]/bv*+ba/b";
        }
    }

    private String heightSelector(int height) {
        return "bv*[height=" + height + "]+ba[ext=m4a]/bv*[height=" + height + "]+ba/b[height=" + height + "]/" +
                "bv*[height<=" + height + "]+ba[ext=m4a]/bv*[height<=" + height + "]+ba/b[height<=" + height + "]/bv*+ba[ext=m4a]/bv*+ba/b";
    }

    private String mergeOutputFormat(DownloadTask task) {
        String transcode = normalizeTranscode(task.getTranscodeFormat());
        if ("webm".equals(transcode)) {
            return "webm";
        }
        return "mp4";
    }

    private void addPostProcessing(List<String> command, DownloadTask task) {
        String transcode = normalizeTranscode(task.getTranscodeFormat());
        if ("mp3".equals(transcode)) {
            command.add("-x");
            command.add("--audio-format");
            command.add("mp3");
            return;
        }
        if ("mp4".equals(transcode) || "webm".equals(transcode)) {
            command.add("--remux-video");
            command.add(transcode);
            if (task.isGpuAcceleration()) {
                command.add("--postprocessor-args");
                command.add("ffmpeg:-hwaccel auto");
            }
        }
    }

    private void addSubtitleOptions(List<String> command, DownloadTask task) {
        String language = normalizeSubtitle(task.getSubtitleLanguage());
        if (language == null) {
            return;
        }
        command.add("--write-subs");
        command.add("--write-auto-subs");
        command.add("--sub-langs");
        command.add(language);
        command.add("--convert-subs");
        command.add("srt");
    }

    private String normalizeTranscode(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "none";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("mp4".equals(normalized) || "webm".equals(normalized) || "mp3".equals(normalized)) {
            return normalized;
        }
        return "none";
    }

    private String normalizeSubtitle(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String normalized = value.trim();
        if ("none".equalsIgnoreCase(normalized) || "无".equals(normalized)) {
            return null;
        }
        return normalized;
    }

    private void handleOutputLine(DownloadTask task, String line) {
        DownloadTask latest = repository.findTask(task.getId());
        if (latest == null) {
            return;
        }
        boolean progressLine = false;
        boolean changed = false;
        if (line.startsWith("PROGRESS|") || line.startsWith("download:PROGRESS|")) {
            progressLine = true;
            String payload = line.startsWith("download:") ? line.substring("download:".length()) : line;
            String[] parts = payload.split("\\|", -1);
            if (parts.length >= 4) {
                applyProgress(latest, parsePercent(parts[1]));
                latest.setSpeed(clean(parts[2], "-"));
                latest.setEta(clean(parts[3], "-"));
                changed = true;
            }
        } else if (line.startsWith("[download]")) {
            progressLine = parseDefaultProgress(latest, line);
            changed = progressLine;
        } else if (line.startsWith("FILE:")) {
            latest.setOutputPath(line.substring("FILE:".length()).trim());
            changed = true;
        } else if (line.startsWith("HEIGHT:")) {
            Integer height = parseHeight(line.substring("HEIGHT:".length()));
            if (height != null) {
                detectedHeights.put(task.getId(), height);
            }
        } else if (line.startsWith("WIDTH:")) {
            Integer width = parseHeight(line.substring("WIDTH:".length()));
            if (width != null) {
                detectedWidths.put(task.getId(), width);
            }
        } else if (line.contains("Destination:")) {
            latest.setOutputPath(line.substring(line.indexOf("Destination:") + "Destination:".length()).trim());
            changed = true;
        }
        if (!progressLine) {
            appendLog(latest, line);
        } else if (shouldLogProgress(latest)) {
            appendLog(latest, "下载进度 " + String.format(Locale.ROOT, "%.1f", latest.getProgressPercent()) + "%");
        }
        if (!changed) {
            return;
        }
        if (progressLine && !shouldPersistProgress(latest)) {
            return;
        }
        repository.updateTask(latest);
        emit(latest);
    }

    private boolean parseDefaultProgress(DownloadTask task, String line) {
        Matcher matcher = DOWNLOAD_PROGRESS.matcher(line);
        if (!matcher.find()) {
            return false;
        }
        applyProgress(task, parsePercent(matcher.group(1)));
        task.setSpeed(clean(matcher.group(2), "-"));
        task.setEta(clean(matcher.group(3), "-"));
        return true;
    }

    private void applyProgress(DownloadTask task, double parsed) {
        double current = task.getProgressPercent();
        double next = Math.max(0D, Math.min(99.5D, parsed));
        if (next < current && current < 100D) {
            next = current;
        }
        task.setProgressPercent(next);
    }

    private boolean shouldPersistProgress(DownloadTask task) {
        long now = System.currentTimeMillis();
        Long lastAt = lastProgressWriteAt.get(task.getId());
        Double lastValue = lastProgressValue.get(task.getId());
        double value = task.getProgressPercent();
        boolean due = lastAt == null || now - lastAt.longValue() >= 500L;
        boolean moved = lastValue == null || Math.abs(value - lastValue.doubleValue()) >= 0.5D;
        boolean important = value <= 0D || value >= 100D;
        if (due || moved || important) {
            lastProgressWriteAt.put(task.getId(), Long.valueOf(now));
            lastProgressValue.put(task.getId(), Double.valueOf(value));
            return true;
        }
        return false;
    }

    private boolean shouldLogProgress(DownloadTask task) {
        Double lastValue = lastProgressValue.get(task.getId());
        if (lastValue == null) {
            return true;
        }
        int currentBucket = (int) Math.floor(task.getProgressPercent() / 10D);
        int lastBucket = (int) Math.floor(lastValue.doubleValue() / 10D);
        return currentBucket > lastBucket || task.getProgressPercent() >= 100D;
    }

    private double parsePercent(String raw) {
        if (raw == null) return 0;
        try {
            return Double.parseDouble(raw.replace("%", "").trim());
        } catch (Exception ignored) {
            return 0;
        }
    }

    private Integer parseHeight(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            String value = raw.replace("p", "").trim();
            if (value.isEmpty() || "NA".equalsIgnoreCase(value)) {
                return null;
            }
            return Integer.valueOf(Integer.parseInt(value));
        } catch (Exception ignored) {
            return null;
        }
    }

    private String clean(String value, String fallback) {
        if (value == null || value.trim().isEmpty() || "NA".equalsIgnoreCase(value.trim())) {
            return fallback;
        }
        return value.trim();
    }

    private void fail(DownloadTask task, String message) {
        if (task == null) {
            return;
        }
        // 不覆盖已被用户暂停或取消的状态
        String currentStatus = task.getStatus();
        if ("paused".equals(currentStatus) || "canceled".equals(currentStatus)) {
            appendLog(task, "进程异常: " + (message == null ? "未知错误" : message) + "（状态保持 " + currentStatus + "）");
            repository.updateTask(task);
            return;
        }
        // 再次从 DB 检查最新状态，防止并发覆盖
        DownloadTask latest = repository.findTask(task.getId());
        if (latest != null) {
            String dbStatus = latest.getStatus();
            if ("paused".equals(dbStatus) || "canceled".equals(dbStatus)) {
                appendLog(latest, "进程异常: " + (message == null ? "未知错误" : message) + "（状态保持 " + dbStatus + "）");
                repository.updateTask(latest);
                emit(latest);
                return;
            }
            task = latest;
        }
        task.setStatus("failed");
        task.setErrorMessage(message == null ? "未知错误" : message);
        task.setFinishedAt(Instant.now());
        appendLog(task, "失败: " + task.getErrorMessage());
        repository.updateTask(task);
        emit(task);
    }

    private void appendLog(DownloadTask task, String line) {
        String current = task.getLog() == null ? "" : task.getLog();
        String next = current + "[" + Instant.now() + "] " + line + System.lineSeparator();
        if (next.length() > 40000) {
            next = next.substring(next.length() - 40000);
        }
        task.setLog(next);
    }

    private void emit(DownloadTask task) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.get(task.getId());
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : list) {
            send(emitter, task);
        }
    }

    private void send(SseEmitter emitter, DownloadTask task) {
        try {
            emitter.send(SseEmitter.event()
                    .name("task")
                    .data(task, MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            CopyOnWriteArrayList<SseEmitter> list = emitters.get(task.getId());
            if (list != null) {
                list.remove(emitter);
            }
        }
    }

    private void addCookieArgs(List<String> command) {
        AppSettings settings = settingsService.getSettings();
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

    private String printable(List<String> command) {
        List<String> parts = new ArrayList<String>();
        for (String part : command) {
            if (part.contains(" ") || part.contains("|")) {
                parts.add("\"" + part + "\"");
            } else {
                parts.add(part);
            }
        }
        return String.join(" ", parts);
    }

    private String textOr(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private boolean sameText(String left, String right) {
        String a = left == null || left.trim().isEmpty() ? null : left.trim();
        String b = right == null || right.trim().isEmpty() ? null : right.trim();
        return a == null ? b == null : a.equals(b);
    }

    private List<DownloadTask> hydrateFileInfo(List<DownloadTask> tasks) {
        for (DownloadTask task : tasks) {
            hydrateFileInfo(task);
        }
        return tasks;
    }

    private void hydrateFileInfo(DownloadTask task) {
        if (task == null || task.getOutputPath() == null || task.getOutputPath().trim().isEmpty()) {
            return;
        }
        File file = resolveOutputFile(task);
        if (file == null) {
            return;
        }
        boolean shouldPersist = false;
        String resolvedPath = file.getAbsolutePath();
        if (!resolvedPath.equals(task.getOutputPath())) {
            shouldPersist = true;
        }
        task.setOutputPath(file.getAbsolutePath());
        task.setFileName(file.getName());
        task.setFileExtension(extension(file.getName()));
        task.setFileSizeBytes(file.length());
        if (task.getDurationSeconds() == null || task.getDurationSeconds().longValue() <= 0L) {
            Long duration = probeDurationSeconds(file);
            if (duration != null && duration.longValue() > 0L) {
                task.setDurationSeconds(duration);
                shouldPersist = true;
            }
        }
        String previousCoverPath = task.getCoverPath();
        locateCoverPath(task);
        if (!sameText(previousCoverPath, task.getCoverPath())) {
            shouldPersist = true;
        }
        if (shouldPersist) {
            repository.updateTask(task);
        }
    }

    private String locateCoverPath(DownloadTask task) {
        if (task == null) {
            return null;
        }
        if (task.getCoverPath() != null && !task.getCoverPath().trim().isEmpty()) {
            File current = new File(task.getCoverPath());
            if (isPlatformCoverFile(task, current)) {
                return current.getAbsolutePath();
            }
            task.setCoverPath(null);
        }
        File output = task.getOutputPath() == null ? null : new File(task.getOutputPath());
        String marker = extractBracketId(task.getOutputPath());
        File platformDir = task.getSaveDir() == null || task.getPlatform() == null
                ? null
                : new File(task.getSaveDir(), platformService.safeFolderName(task.getPlatform()));
        if (platformDir == null) {
            return null;
        }
        File cover = findCoverIn(new File(platformDir, "cover"), marker, output == null ? null : output.getName());
        if (cover != null) {
            task.setCoverPath(cover.getAbsolutePath());
            return cover.getAbsolutePath();
        }
        return null;
    }

    private boolean isPlatformCoverFile(DownloadTask task, File file) {
        if (task == null || file == null || !file.exists() || !file.isFile() ||
                task.getSaveDir() == null || task.getPlatform() == null) {
            return false;
        }
        File platformCoverDir = new File(new File(task.getSaveDir(), platformService.safeFolderName(task.getPlatform())), "cover");
        try {
            Path expected = platformCoverDir.toPath().toRealPath();
            Path actualParent = file.getParentFile().toPath().toRealPath();
            return expected.equals(actualParent);
        } catch (Exception ignored) {
            return false;
        }
    }

    private void copyCoverToVideoFolder(DownloadTask task) {
        if (task == null || !task.isDownloadThumbnail() || task.getOutputPath() == null || task.getCoverPath() == null) {
            return;
        }
        try {
            File output = new File(task.getOutputPath());
            File outputDir = output.getParentFile();
            File cover = new File(task.getCoverPath());
            if (outputDir == null || !outputDir.exists() || !cover.exists() || !cover.isFile()) {
                return;
            }
            File platformDir = new File(task.getSaveDir(), platformService.safeFolderName(task.getPlatform()));
            if (sameFile(outputDir, platformDir)) {
                return;
            }
            File localCover = new File(outputDir, cover.getName());
            if (!sameFile(cover, localCover)) {
                Files.copy(cover.toPath(), localCover.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            appendLog(task, "复制封面到视频文件夹失败: " + e.getMessage());
        }
    }

    private boolean sameFile(File left, File right) {
        if (left == null || right == null) {
            return false;
        }
        try {
            return left.toPath().toRealPath().equals(right.toPath().toRealPath());
        } catch (Exception ignored) {
            return left.getAbsolutePath().equalsIgnoreCase(right.getAbsolutePath());
        }
    }

    private File findCoverIn(File folder, String marker, String outputFileName) {
        if (folder == null || !folder.exists() || !folder.isDirectory()) {
            return null;
        }
        File[] files = folder.listFiles();
        if (files == null || files.length == 0) {
            return null;
        }
        String base = baseName(outputFileName);
        File best = null;
        for (File file : files) {
            if (!file.isFile() || !isImageFileName(file.getName())) {
                continue;
            }
            String name = file.getName();
            boolean markerMatch = marker != null && name.contains(marker);
            boolean baseMatch = base != null && baseName(name).equalsIgnoreCase(base);
            if (markerMatch || baseMatch) {
                if (best == null || file.lastModified() > best.lastModified()) {
                    best = file;
                }
            }
        }
        return best;
    }

    private File resolveOutputFile(DownloadTask task) {
        File file = new File(task.getOutputPath());
        if (file.exists() && file.isFile()) {
            return file;
        }
        String marker = extractBracketId(task.getOutputPath());
        if (marker == null || task.getSaveDir() == null || task.getPlatform() == null) {
            return null;
        }
        File platformDir = new File(task.getSaveDir(), platformService.safeFolderName(task.getPlatform()));
        if (!platformDir.exists() || !platformDir.isDirectory()) {
            return null;
        }
        List<Path> matches = new ArrayList<Path>();
        try (Stream<Path> stream = Files.walk(platformDir.toPath(), 4)) {
            stream.filter(path -> Files.isRegularFile(path))
                    .filter(path -> isPreviewFileName(path.getFileName().toString()))
                    .filter(path -> path.getFileName().toString().contains(marker))
                    .forEach(path -> matches.add(path));
        } catch (Exception ignored) {
            return null;
        }
        if (matches.isEmpty()) {
            return null;
        }
        matches.sort((a, b) -> Long.compare(fileLength(b), fileLength(a)));
        return matches.get(0).toFile();
    }

    private String extractBracketId(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = Pattern.compile("\\[([^\\[\\]]{6,})\\]").matcher(value);
        String result = null;
        while (matcher.find()) {
            result = matcher.group(1);
        }
        return result;
    }

    private boolean isPreviewFileName(String fileName) {
        String ext = extension(fileName);
        return "mp4".equals(ext) || "webm".equals(ext) || "mkv".equals(ext) || "mov".equals(ext) || "m4v".equals(ext) ||
                "mp3".equals(ext) || "m4a".equals(ext) || "aac".equals(ext) || "wav".equals(ext) || "flac".equals(ext) || "ogg".equals(ext);
    }

    private boolean isImageFileName(String fileName) {
        String ext = extension(fileName);
        return "jpg".equals(ext) || "jpeg".equals(ext) || "png".equals(ext) || "webp".equals(ext);
    }

    private long fileLength(Path path) {
        try {
            return Files.size(path);
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private Long probeDurationSeconds(File file) {
        if (file == null || !file.exists() || !file.isFile()) {
            return null;
        }
        Process process = null;
        try {
            List<String> command = new ArrayList<String>();
            command.add(ffprobeCommand);
            command.add("-v");
            command.add("error");
            command.add("-show_entries");
            command.add("format=duration");
            command.add("-of");
            command.add("default=noprint_wrappers=1:nokey=1");
            command.add(file.getAbsolutePath());
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
            String line;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                line = reader.readLine();
            }
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0 || line == null || line.trim().isEmpty()) {
                return null;
            }
            double seconds = Double.parseDouble(line.trim());
            return Long.valueOf(Math.max(1L, Math.round(seconds)));
        } catch (Exception ignored) {
            if (process != null) {
                process.destroyForcibly();
            }
            return null;
        }
    }

    private String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int index = fileName.lastIndexOf('.');
        if (index < 0 || index == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    private String baseName(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return null;
        }
        int index = fileName.lastIndexOf('.');
        return index < 0 ? fileName : fileName.substring(0, index);
    }

    private String normalizeStatusGroup(String statusGroup) {
        if ("all".equals(statusGroup) || "completed".equals(statusGroup) || "failed".equals(statusGroup)) {
            return statusGroup;
        }
        return "in_progress";
    }

    private DownloadTask ensureResolutionPrefix(DownloadTask task) {
        if (task == null || task.getOutputPath() == null || task.getOutputPath().trim().isEmpty()) {
            return task;
        }
        String prefix = resolutionPrefix(task);
        if (prefix == null) {
            return task;
        }
        try {
            Path source = new File(task.getOutputPath()).toPath();
            if (!Files.exists(source) || !Files.isRegularFile(source)) {
                return task;
            }
            String fileName = source.getFileName().toString();
            if (hasResolutionPrefix(fileName)) {
                return task;
            }
            Path target = source.resolveSibling(prefix + " " + fileName);
            if (Files.exists(target)) {
                return task;
            }
            Files.move(source, target);
            task.setOutputPath(target.toFile().getAbsolutePath());
            appendLog(task, "已按分辨率重命名: " + target.getFileName().toString());
        } catch (Exception e) {
            appendLog(task, "分辨率前缀重命名失败: " + e.getMessage());
        }
        return task;
    }

    private String resolutionPrefix(DownloadTask task) {
        Integer height = detectedHeights.get(task.getId());
        Integer width = detectedWidths.get(task.getId());

        // 如果运行时没有捕获到宽高，尝试从用户选择的分辨率中解析高度
        if (height == null) {
            height = parseSelectedHeight(task.getSelectedResolution());
        }
        if (height == null || height.intValue() <= 0) {
            return null;
        }

        int h = height.intValue();
        int w = (width != null && width.intValue() > 0) ? width.intValue() : 0;

        // 优先使用像素面积（width × height）进行分类，兼容横屏、竖屏及各种宽高比。
        // 面积阈值取对应标准横屏分辨率面积的一半，这样横屏和竖屏都能正确归类。
        if (w > 0) {
            long pixels = (long) w * h;
            if (pixels >= 16_588_800L) return "8K";   // >= 7680×4320 / 2
            if (pixels >=  4_147_200L) return "4K";   // >= 3840×2160 / 2
            if (pixels >=  1_843_200L) return "2K";   // >= 2560×1440 / 2
            if (pixels >=  1_036_800L) return "1080P"; // >= 1920×1080 / 2
            if (pixels >=    460_800L) return "720P";  // >= 1280×720  / 2
            if (pixels >=    204_960L) return "480P";  // >= 854×480   / 2
            return h + "P";
        }

        // 没有宽度信息时，退回到以长边（高度）为基准的传统判断
        if (h >= 4320) return "8K";
        if (h >= 2160) return "4K";
        if (h >= 1440) return "2K";
        if (h >= 1080) return "1080P";
        if (h >= 720) return "720P";
        if (h >= 480) return "480P";
        return h + "P";
    }

    private Integer parseSelectedHeight(String resolution) {
        if (resolution == null) {
            return null;
        }
        String value = resolution.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("format:")) {
            String[] parts = value.split(":");
            if (parts.length >= 3) {
                return parseHeight(parts[2]);
            }
        }
        return parseHeight(value);
    }

    private boolean hasResolutionPrefix(String fileName) {
        String normalized = fileName == null ? "" : fileName.toUpperCase(Locale.ROOT);
        return normalized.matches("^(8K|4K|2K|1080P|720P|480P|360P)(\\s|-|_).*");
    }

    private void stopProcess(String id) {
        Process process = processes.remove(id);
        if (process == null) {
            return;
        }
        try {
            process.destroyForcibly();
            process.waitFor(3000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // 进程已终止
        }
    }

    private void cleanupRunningArtifacts(DownloadTask task) {
        if (task == null) {
            return;
        }
        try {
            int deleted = deleteTaskArtifacts(task, false);
            if (deleted > 0) {
                appendLog(task, "已清理取消任务留下的本地临时文件: " + deleted + " 项");
            }
        } catch (Exception e) {
            appendLog(task, "清理取消任务本地文件失败: " + e.getMessage());
        }
        repository.updateTask(task);
    }

    private void deleteOutputFile(DownloadTask task) {
        String outputPath = task.getOutputPath();
        if (outputPath == null || outputPath.trim().isEmpty()) {
            VideoRecord record = repository.findVideoRecordByTaskId(task.getId());
            outputPath = record == null ? null : record.getOutputPath();
        }
        if (outputPath == null || outputPath.trim().isEmpty()) {
            throw new IllegalArgumentException("没有可删除的本地文件路径");
        }
        try {
            deleteTaskArtifacts(task, true);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("删除本地文件失败: " + e.getMessage());
        }
    }

    private int deleteTaskArtifacts(DownloadTask task, boolean requireOutputPath) throws Exception {
        String outputPath = task.getOutputPath();
        if (outputPath == null || outputPath.trim().isEmpty()) {
            VideoRecord record = repository.findVideoRecordByTaskId(task.getId());
            outputPath = record == null ? null : record.getOutputPath();
        }
        Path output = outputPath == null || outputPath.trim().isEmpty() ? null : new File(outputPath).toPath();
        if (task.isDownloadThumbnail()) {
            Path folder = activeVideoDirs.get(task.getId());
            if (folder == null && output != null) {
                folder = output.getParent();
            }
            int deleted = deleteFolderIfSafe(task, folder);
            if (deleted > 0) {
                deleteCoverFile(task);
                return deleted;
            }
        }
        if (output == null) {
            if (requireOutputPath) {
                throw new IllegalArgumentException("没有可删除的本地文件路径");
            }
            return 0;
        }
        if (Files.exists(output) && !Files.isRegularFile(output)) {
            throw new IllegalArgumentException("目标不是普通文件，已停止删除: " + outputPath);
        }
        int deleted = deleteFileAndTemporarySiblings(task, output);
        deleteCoverFile(task);
        return deleted;
    }

    private int deleteFileAndTemporarySiblings(DownloadTask task, Path path) throws Exception {
        if (path == null) {
            return 0;
        }
        Path parent = path.getParent();
        if (parent == null) {
            return 0;
        }
        Set<Path> candidates = new LinkedHashSet<Path>();
        candidates.add(path);
        String fileName = path.getFileName().toString();
        String marker = extractBracketId(fileName);
        String stem = baseName(fileName);
        candidates.add(parent.resolve(fileName + ".part"));
        candidates.add(parent.resolve(fileName + ".ytdl"));
        if (Files.exists(parent) && Files.isDirectory(parent)) {
            try (Stream<Path> stream = Files.list(parent)) {
                stream.filter(candidate -> Files.isRegularFile(candidate))
                        .filter(candidate -> isRelatedTemporaryFile(candidate.getFileName().toString(), fileName, marker, stem))
                        .forEach(candidate -> candidates.add(candidate));
            }
        }
        int deleted = 0;
        for (Path candidate : candidates) {
            if (Files.exists(candidate) && Files.isRegularFile(candidate)) {
                deletePathWithRetry(candidate);
                deleted++;
            }
        }
        return deleted;
    }

    private boolean isRelatedTemporaryFile(String name, String fileName, String marker, String stem) {
        if (name == null || fileName == null) {
            return false;
        }
        if (name.equals(fileName) || name.equals(fileName + ".part") || name.equals(fileName + ".ytdl") || name.startsWith(fileName + ".part")) {
            return true;
        }
        if (marker != null && name.contains(marker)) {
            return isPreviewFileName(name) || isImageFileName(name) || name.contains(".part") || name.endsWith(".ytdl");
        }
        return stem != null && name.startsWith(stem) && (name.contains(".part") || name.endsWith(".ytdl"));
    }

    private boolean hasOutputReference(DownloadTask task) {
        if (task == null) {
            return false;
        }
        if (task.getOutputPath() != null && !task.getOutputPath().trim().isEmpty()) {
            return true;
        }
        VideoRecord record = repository.findVideoRecordByTaskId(task.getId());
        return record != null && record.getOutputPath() != null && !record.getOutputPath().trim().isEmpty();
    }

    private void deleteCoverFile(DownloadTask task) {
        locateCoverPath(task);
        if (task.getCoverPath() == null || task.getCoverPath().trim().isEmpty()) {
            return;
        }
        try {
            Path cover = new File(task.getCoverPath()).toPath();
            if (Files.exists(cover) && Files.isRegularFile(cover)) {
                Files.deleteIfExists(cover);
            }
        } catch (Exception ignored) {
            // The video deletion should not fail just because a cover image is locked.
        }
    }

    private boolean deleteVideoFolderIfSafe(DownloadTask task, Path videoPath) throws Exception {
        if (!Files.exists(videoPath) || !Files.isRegularFile(videoPath)) {
            return false;
        }
        Path folder = videoPath.getParent();
        return deleteFolderIfSafe(task, folder) > 0;
    }

    private int deleteFolderIfSafe(DownloadTask task, Path folder) throws Exception {
        if (folder == null || !Files.isDirectory(folder)) {
            return 0;
        }
        File platformDir = new File(task.getSaveDir(), platformService.safeFolderName(task.getPlatform()));
        Path base = platformDir.toPath().toRealPath();
        Path candidate = folder.toRealPath();
        if (!candidate.startsWith(base) || candidate.equals(base)) {
            return 0;
        }
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> stream = Files.walk(candidate)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> paths.add(path));
        }
        int deleted = 0;
        for (Path path : paths) {
            deletePathWithRetry(path);
            deleted++;
        }
        return deleted;
    }

    private void deletePathWithRetry(Path path) throws Exception {
        try {
            Files.deleteIfExists(path);
        } catch (Exception first) {
            Thread.sleep(250L);
            Files.deleteIfExists(path);
        }
    }
}
