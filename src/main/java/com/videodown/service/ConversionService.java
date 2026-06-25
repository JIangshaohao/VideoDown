package com.videodown.service;

import com.videodown.model.AppSettings;
import com.videodown.model.ConversionRequest;
import com.videodown.model.ConversionTask;
import com.videodown.repo.AppRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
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
import java.util.stream.Stream;

@Service
public class ConversionService {
    private static final Set<String> VIDEO_EXTENSIONS = new HashSet<String>();
    private static final Set<String> OUTPUT_FORMATS = new HashSet<String>();

    static {
        String[] video = {"mp4", "mkv", "mov", "webm", "avi", "flv", "wmv", "m4v"};
        for (String value : video) {
            VIDEO_EXTENSIONS.add(value);
            OUTPUT_FORMATS.add(value);
        }
        OUTPUT_FORMATS.add("mp3");
    }

    private final AppRepository repository;
    private final SettingsService settingsService;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Queue<String> pending = new ConcurrentLinkedQueue<String>();
    private final Map<String, Process> processes = new ConcurrentHashMap<String, Process>();
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>();
    private final Object schedulerLock = new Object();
    private int activeCount = 0;

    @Value("${app.ffmpeg-command:ffmpeg}")
    private String ffmpegCommand;

    @Value("${app.ffprobe-command:ffprobe}")
    private String ffprobeCommand;

    public ConversionService(AppRepository repository, SettingsService settingsService) {
        this.repository = repository;
        this.settingsService = settingsService;
    }

    @PreDestroy
    public void shutdown() {
        for (Process process : processes.values()) {
            process.destroyForcibly();
        }
        executor.shutdownNow();
    }

    public List<ConversionTask> list() {
        List<ConversionTask> tasks = repository.listConversionTasks();
        for (ConversionTask task : tasks) {
            hydrateMetadata(task);
        }
        return tasks;
    }

    public List<ConversionTask> create(ConversionRequest request) {
        if (request == null || request.getInputPaths() == null || request.getInputPaths().isEmpty()) {
            throw new IllegalArgumentException("请选择要转换的视频文件或文件夹");
        }
        String outputFormat = normalizeOutputFormat(request.getOutputFormat());
        String inputFormat = normalizeInputFormat(request.getInputFormat());
        List<File> files = expandInputs(request.getInputPaths(), inputFormat);
        if (files.isEmpty()) {
            throw new IllegalArgumentException("没有找到符合条件的视频文件");
        }
        File outputDir = convertedDirectory();
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            throw new IllegalArgumentException("无法创建转换输出目录: " + outputDir.getAbsolutePath());
        }

        List<ConversionTask> created = new ArrayList<ConversionTask>();
        for (File file : files) {
            ConversionTask task = new ConversionTask();
            task.setId(UUID.randomUUID().toString());
            task.setInputPath(file.getAbsolutePath());
            task.setInputFormat(extension(file.getName()));
            task.setOutputFormat(outputFormat);
            task.setOutputPath(uniqueOutputPath(outputDir, file, outputFormat));
            task.setStatus("queued");
            task.setProgressPercent(0D);
            task.setDurationSeconds(probeDurationSeconds(file));
            task.setInputFileSizeBytes(Long.valueOf(file.length()));
            task.setFileSizeBytes(Long.valueOf(0L));
            task.setResolution(probeResolution(file));
            task.setThumbnailPath(null);
            task.setLog("");
            task.setCreatedAt(Instant.now());
            repository.insertConversionTask(task);
            scheduleThumbnail(task.getId(), file, outputDir);
            created.add(task);
        }
        return created;
    }

    public List<ConversionTask> startAll(String outputFormat) {
        List<ConversionTask> queued = repository.listQueuedConversionTasks();
        for (ConversionTask task : queued) {
            updateOutputFormat(task, outputFormat);
            pending.add(task.getId());
        }
        schedule();
        return repository.listConversionTasks();
    }

    public ConversionTask start(String id, String outputFormat) {
        ConversionTask task = repository.findConversionTask(id);
        if (task == null) {
            throw new IllegalArgumentException("转换任务不存在");
        }
        if ("running".equals(task.getStatus())) {
            return task;
        }
        if ("completed".equals(task.getStatus())) {
            throw new IllegalArgumentException("已完成的转换任务无需重复开始");
        }
        if (!"queued".equals(task.getStatus())) {
            task.setStatus("queued");
            task.setProgressPercent(0D);
            task.setErrorMessage(null);
        }
        updateOutputFormat(task, outputFormat);
        repository.updateConversionTask(task);
        pending.add(task.getId());
        schedule();
        return task;
    }

    public ConversionTask cancel(String id) {
        ConversionTask task = repository.findConversionTask(id);
        if (task == null) {
            throw new IllegalArgumentException("转换任务不存在");
        }
        Process process = processes.get(id);
        if (process != null) {
            process.destroyForcibly();
        }
        if ("queued".equals(task.getStatus()) || "running".equals(task.getStatus())) {
            pending.remove(id);
            task.setStatus("canceled");
            task.setFinishedAt(Instant.now());
            appendLog(task, "用户取消转换任务");
            repository.updateConversionTask(task);
            emit(task);
        }
        return task;
    }

    public void delete(String id, boolean deleteFile) {
        ConversionTask task = repository.findConversionTask(id);
        if (task == null) {
            throw new IllegalArgumentException("转换任务不存在");
        }
        if ("running".equals(task.getStatus()) || processes.containsKey(id)) {
            throw new IllegalArgumentException("进行中的转换任务不能删除，请先取消任务");
        }
        pending.remove(id);
        if (deleteFile && task.getOutputPath() != null && !task.getOutputPath().trim().isEmpty()) {
            try {
                Files.deleteIfExists(new File(task.getOutputPath()).toPath());
            } catch (Exception e) {
                throw new IllegalArgumentException("删除转换文件失败: " + e.getMessage());
            }
        }
        repository.deleteConversionTask(id);
    }

    public SseEmitter events(String id) {
        SseEmitter emitter = new SseEmitter(0L);
        CopyOnWriteArrayList<SseEmitter> list = emitters.computeIfAbsent(id, key -> new CopyOnWriteArrayList<SseEmitter>());
        list.add(emitter);
        emitter.onCompletion(() -> list.remove(emitter));
        emitter.onTimeout(() -> list.remove(emitter));
        emitter.onError(error -> list.remove(emitter));
        ConversionTask task = repository.findConversionTask(id);
        if (task != null) {
            send(emitter, task);
        }
        return emitter;
    }

    private void schedule() {
        synchronized (schedulerLock) {
            while (activeCount < 1) {
                String id = pending.poll();
                if (id == null) {
                    break;
                }
                ConversionTask task = repository.findConversionTask(id);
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
        ConversionTask task = repository.findConversionTask(id);
        if (task == null) {
            return;
        }
        task.setStatus("running");
        task.setProgressPercent(0D);
        appendLog(task, "开始转换");
        repository.updateConversionTask(task);
        emit(task);

        File input = new File(task.getInputPath());
        if (!input.exists() || !input.isFile()) {
            fail(task, "输入文件不存在: " + task.getInputPath());
            return;
        }
        List<String> command = buildCommand(task);
        appendLog(task, "执行命令: " + printable(command));
        repository.updateConversionTask(task);
        emit(task);

        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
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
            ConversionTask latest = repository.findConversionTask(task.getId());
            if (latest == null || "canceled".equals(latest.getStatus())) {
                return;
            }
            if (exitCode == 0) {
                File output = new File(latest.getOutputPath());
                latest.setStatus("completed");
                latest.setProgressPercent(100D);
                latest.setFinishedAt(Instant.now());
                latest.setFileSizeBytes(Long.valueOf(output.exists() && output.isFile() ? output.length() : 0L));
                appendLog(latest, "转换完成");
                repository.updateConversionTask(latest);
                emit(latest);
            } else {
                fail(latest, "ffmpeg 退出码: " + exitCode);
            }
        } catch (Exception e) {
            if (process != null) {
                process.destroyForcibly();
            }
            fail(repository.findConversionTask(task.getId()), e.getMessage());
        } finally {
            processes.remove(task.getId());
        }
    }

    private List<String> buildCommand(ConversionTask task) {
        List<String> command = new ArrayList<String>();
        command.add(ffmpegCommand);
        command.add("-y");
        command.add("-i");
        command.add(task.getInputPath());
        addCodecOptions(command, task.getOutputFormat());
        command.add("-progress");
        command.add("pipe:1");
        command.add("-nostats");
        command.add(task.getOutputPath());
        return command;
    }

    private void updateOutputFormat(ConversionTask task, String requestedFormat) {
        String outputFormat = normalizeOutputFormat(requestedFormat);
        if (requestedFormat == null || requestedFormat.trim().isEmpty() || outputFormat.equals(task.getOutputFormat())) {
            return;
        }
        File input = new File(task.getInputPath());
        task.setOutputFormat(outputFormat);
        task.setOutputPath(uniqueOutputPath(convertedDirectory(), input, outputFormat));
    }

    private void hydrateMetadata(ConversionTask task) {
        if (task == null || task.getInputPath() == null || task.getInputPath().trim().isEmpty()) {
            return;
        }
        File input = new File(task.getInputPath());
        if (!input.exists() || !input.isFile()) {
            return;
        }
        boolean changed = false;
        if (task.getInputFileSizeBytes() == null || task.getInputFileSizeBytes().longValue() <= 0L) {
            task.setInputFileSizeBytes(Long.valueOf(input.length()));
            changed = true;
        }
        if (task.getDurationSeconds() == null || task.getDurationSeconds().longValue() <= 0L) {
            Long duration = probeDurationSeconds(input);
            if (duration != null && duration.longValue() > 0L) {
                task.setDurationSeconds(duration);
                changed = true;
            }
        }
        if (task.getResolution() == null || task.getResolution().trim().isEmpty()) {
            String resolution = probeResolution(input);
            if (resolution != null && !resolution.trim().isEmpty()) {
                task.setResolution(resolution);
                changed = true;
            }
        }
        if (changed) {
            repository.updateConversionTask(task);
        }
    }

    private void scheduleThumbnail(String id, File input, File outputDir) {
        executor.submit(() -> {
            String thumbnail = createThumbnail(input, outputDir, id);
            if (thumbnail == null || thumbnail.trim().isEmpty()) {
                return;
            }
            ConversionTask latest = repository.findConversionTask(id);
            if (latest == null) {
                return;
            }
            latest.setThumbnailPath(thumbnail);
            repository.updateConversionTask(latest);
            emit(latest);
        });
    }

    private void addCodecOptions(List<String> command, String outputFormat) {
        if ("mp3".equals(outputFormat)) {
            command.add("-vn");
            command.add("-codec:a");
            command.add("libmp3lame");
            command.add("-q:a");
            command.add("2");
            return;
        }
        if ("webm".equals(outputFormat)) {
            command.add("-c:v");
            command.add("libvpx-vp9");
            command.add("-b:v");
            command.add("0");
            command.add("-crf");
            command.add("32");
            command.add("-c:a");
            command.add("libopus");
            return;
        }
        if ("wmv".equals(outputFormat)) {
            command.add("-c:v");
            command.add("wmv2");
            command.add("-c:a");
            command.add("wmav2");
            return;
        }
        if ("flv".equals(outputFormat)) {
            command.add("-c:v");
            command.add("flv");
            command.add("-c:a");
            command.add("libmp3lame");
            return;
        }
        if ("avi".equals(outputFormat)) {
            command.add("-c:v");
            command.add("mpeg4");
            command.add("-q:v");
            command.add("4");
            command.add("-c:a");
            command.add("libmp3lame");
            return;
        }
        command.add("-c:v");
        command.add("libx264");
        command.add("-preset");
        command.add("veryfast");
        command.add("-crf");
        command.add("22");
        command.add("-c:a");
        command.add("aac");
    }

    private void handleOutputLine(ConversionTask task, String line) {
        ConversionTask latest = repository.findConversionTask(task.getId());
        if (latest == null) {
            return;
        }
        if (line.startsWith("out_time_ms=")) {
            Long duration = latest.getDurationSeconds();
            if (duration != null && duration.longValue() > 0L) {
                try {
                    long outMs = Long.parseLong(line.substring("out_time_ms=".length()).trim());
                    double seconds = outMs / 1000000D;
                    double percent = Math.max(0D, Math.min(99.5D, seconds * 100D / duration.doubleValue()));
                    if (percent >= latest.getProgressPercent()) {
                        latest.setProgressPercent(percent);
                        repository.updateConversionTask(latest);
                        emit(latest);
                    }
                } catch (Exception ignored) {
                }
            }
        } else if ("progress=end".equals(line.trim())) {
            latest.setProgressPercent(100D);
            repository.updateConversionTask(latest);
            emit(latest);
        } else if (!line.trim().isEmpty() && !line.contains("=")) {
            appendLog(latest, line);
            repository.updateConversionTask(latest);
        }
    }

    private List<File> expandInputs(List<String> inputPaths, String inputFormat) {
        List<File> files = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        for (String path : inputPaths) {
            if (path == null || path.trim().isEmpty()) {
                continue;
            }
            File file = new File(path.trim());
            if (file.isDirectory()) {
                collectVideos(file, inputFormat, files, seen);
            } else if (file.isFile() && accepts(file, inputFormat)) {
                addFile(file, files, seen);
            }
        }
        return files;
    }

    private void collectVideos(File directory, String inputFormat, List<File> files, Set<String> seen) {
        try (Stream<Path> stream = Files.walk(directory.toPath())) {
            stream.filter(path -> Files.isRegularFile(path))
                    .filter(path -> !isInsideConverted(directory.toPath(), path))
                    .map(Path::toFile)
                    .filter(file -> accepts(file, inputFormat))
                    .forEach(file -> addFile(file, files, seen));
        } catch (Exception e) {
            throw new IllegalArgumentException("扫描文件夹失败: " + e.getMessage());
        }
    }

    private boolean isInsideConverted(Path root, Path path) {
        Path relative = root.relativize(path);
        for (Path part : relative) {
            if ("converted".equalsIgnoreCase(part.toString())) {
                return true;
            }
        }
        return false;
    }

    private void addFile(File file, List<File> files, Set<String> seen) {
        try {
            String key = file.getCanonicalPath();
            if (seen.add(key)) {
                files.add(file);
            }
        } catch (Exception ignored) {
            if (seen.add(file.getAbsolutePath())) {
                files.add(file);
            }
        }
    }

    private boolean accepts(File file, String inputFormat) {
        String extension = extension(file.getName());
        if (!VIDEO_EXTENSIONS.contains(extension)) {
            return false;
        }
        return "all".equals(inputFormat) || inputFormat.equals(extension);
    }

    private File convertedDirectory() {
        AppSettings settings = settingsService.getSettings();
        return new File(settings.getDownloadDir(), "converted");
    }

    private String uniqueOutputPath(File outputDir, File input, String outputFormat) {
        String base = stripExtension(input.getName());
        File output = new File(outputDir, base + "." + outputFormat);
        int index = 1;
        while (output.exists()) {
            output = new File(outputDir, base + " (" + index + ")." + outputFormat);
            index++;
        }
        return output.getAbsolutePath();
    }

    private Long probeDurationSeconds(File file) {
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

    private String probeResolution(File file) {
        if (file == null || !file.exists() || !file.isFile()) {
            return null;
        }
        Process process = null;
        try {
            List<String> command = new ArrayList<String>();
            command.add(ffprobeCommand);
            command.add("-v");
            command.add("error");
            command.add("-select_streams");
            command.add("v:0");
            command.add("-show_entries");
            command.add("stream=width,height");
            command.add("-of");
            command.add("csv=s=x:p=0");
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
            String resolution = line.trim().toLowerCase(Locale.ROOT);
            return resolution.matches("\\d+x\\d+") ? resolution : null;
        } catch (Exception ignored) {
            if (process != null) {
                process.destroyForcibly();
            }
            return null;
        }
    }

    private String createThumbnail(File input, File outputDir, String id) {
        if (input == null || !input.exists() || !input.isFile() || id == null || id.trim().isEmpty()) {
            return null;
        }
        File thumbDir = new File(outputDir, ".thumbs");
        if (!thumbDir.exists() && !thumbDir.mkdirs()) {
            return null;
        }
        File thumbnail = new File(thumbDir, id + ".jpg");
        if (thumbnail.exists() && thumbnail.isFile() && thumbnail.length() > 0L) {
            return thumbnail.getAbsolutePath();
        }
        if (runThumbnailCommand(input, thumbnail, "00:00:01")) {
            return thumbnail.getAbsolutePath();
        }
        return runThumbnailCommand(input, thumbnail, "00:00:00") ? thumbnail.getAbsolutePath() : null;
    }

    private boolean runThumbnailCommand(File input, File thumbnail, String seek) {
        Process process = null;
        try {
            List<String> command = new ArrayList<String>();
            command.add(ffmpegCommand);
            command.add("-y");
            command.add("-ss");
            command.add(seek);
            command.add("-i");
            command.add(input.getAbsolutePath());
            command.add("-frames:v");
            command.add("1");
            command.add("-vf");
            command.add("scale=360:-1");
            command.add(thumbnail.getAbsolutePath());
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
            if (!process.waitFor(12, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0 && thumbnail.exists() && thumbnail.isFile() && thumbnail.length() > 0L;
        } catch (Exception ignored) {
            if (process != null) {
                process.destroyForcibly();
            }
            return false;
        }
    }

    private void fail(ConversionTask task, String message) {
        if (task == null) {
            return;
        }
        task.setStatus("failed");
        task.setErrorMessage(message == null ? "未知错误" : message);
        task.setFinishedAt(Instant.now());
        appendLog(task, "失败: " + task.getErrorMessage());
        repository.updateConversionTask(task);
        emit(task);
    }

    private void appendLog(ConversionTask task, String line) {
        String current = task.getLog() == null ? "" : task.getLog();
        String next = current + "[" + Instant.now() + "] " + line + System.lineSeparator();
        if (next.length() > 40000) {
            next = next.substring(next.length() - 40000);
        }
        task.setLog(next);
    }

    private void emit(ConversionTask task) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.get(task.getId());
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : list) {
            send(emitter, task);
        }
    }

    private void send(SseEmitter emitter, ConversionTask task) {
        try {
            emitter.send(SseEmitter.event().name("task").data(task, MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            CopyOnWriteArrayList<SseEmitter> list = emitters.get(task.getId());
            if (list != null) {
                list.remove(emitter);
            }
        }
    }

    private String normalizeInputFormat(String value) {
        if (value == null || value.trim().isEmpty() || "all".equalsIgnoreCase(value.trim())) {
            return "all";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (VIDEO_EXTENSIONS.contains(normalized)) {
            return normalized;
        }
        return "all";
    }

    private String normalizeOutputFormat(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (!OUTPUT_FORMATS.contains(normalized)) {
            return "mp4";
        }
        return normalized;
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

    private String stripExtension(String fileName) {
        int index = fileName == null ? -1 : fileName.lastIndexOf('.');
        return index <= 0 ? "converted-video" : fileName.substring(0, index);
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
}
