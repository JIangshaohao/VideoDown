package com.videodown.repo;

import com.videodown.model.AppSettings;
import com.videodown.model.ConversionTask;
import com.videodown.model.DownloadTask;
import com.videodown.model.VideoRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import javax.annotation.PostConstruct;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class AppRepository {
    private final JdbcTemplate jdbcTemplate;

    @Value("${app.default-download-dir}")
    private String defaultDownloadDir;

    public AppRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    public void init() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS settings (" +
                "setting_key VARCHAR(100) PRIMARY KEY, setting_value TEXT)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS download_tasks (" +
                "id VARCHAR(64) PRIMARY KEY, url TEXT NOT NULL, platform VARCHAR(100), title TEXT, uploader TEXT, uploader_url TEXT, " +
                "selected_resolution VARCHAR(32), status VARCHAR(32), progress_percent DOUBLE, " +
                "speed VARCHAR(64), eta VARCHAR(64), output_path TEXT, cover_path TEXT, error_message TEXT, log TEXT, " +
                "save_dir TEXT, subtitle_language VARCHAR(64), transcode_format VARCHAR(32), " +
                "gpu_acceleration BOOLEAN, download_thumbnail BOOLEAN, no_playlist BOOLEAN, duration_seconds BIGINT, created_at TIMESTAMP, finished_at TIMESTAMP)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS video_records (" +
                "id VARCHAR(64) PRIMARY KEY, task_id VARCHAR(64), url TEXT NOT NULL, platform VARCHAR(100), " +
                "title TEXT, uploader TEXT, uploader_url TEXT, selected_resolution VARCHAR(32), output_path TEXT, cover_path TEXT, file_name TEXT, " +
                "file_extension VARCHAR(32), file_size_bytes BIGINT, duration_seconds BIGINT, save_dir TEXT, " +
                "created_at TIMESTAMP, downloaded_at TIMESTAMP)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS conversion_tasks (" +
                "id VARCHAR(64) PRIMARY KEY, input_path TEXT NOT NULL, output_path TEXT, " +
                "input_format VARCHAR(32), output_format VARCHAR(32), status VARCHAR(32), " +
                "progress_percent DOUBLE, duration_seconds BIGINT, input_file_size_bytes BIGINT, file_size_bytes BIGINT, " +
                "resolution VARCHAR(64), thumbnail_path TEXT, " +
                "error_message TEXT, log TEXT, created_at TIMESTAMP, finished_at TIMESTAMP)");
        ensureColumn("download_tasks", "uploader", "TEXT");
        ensureColumn("download_tasks", "uploader_url", "TEXT");
        ensureColumn("download_tasks", "cover_path", "TEXT");
        ensureColumn("download_tasks", "subtitle_language", "VARCHAR(64)");
        ensureColumn("download_tasks", "transcode_format", "VARCHAR(32)");
        ensureColumn("download_tasks", "gpu_acceleration", "BOOLEAN");
        ensureColumn("download_tasks", "download_thumbnail", "BOOLEAN");
        ensureColumn("download_tasks", "no_playlist", "BOOLEAN");
        ensureColumn("download_tasks", "duration_seconds", "BIGINT");
        jdbcTemplate.update("UPDATE download_tasks SET no_playlist = TRUE WHERE no_playlist IS NULL");
        ensureColumn("video_records", "uploader", "TEXT");
        ensureColumn("video_records", "uploader_url", "TEXT");
        ensureColumn("video_records", "cover_path", "TEXT");
        ensureColumn("video_records", "duration_seconds", "BIGINT");
        ensureColumn("conversion_tasks", "file_size_bytes", "BIGINT");
        ensureColumn("conversion_tasks", "input_file_size_bytes", "BIGINT");
        ensureColumn("conversion_tasks", "resolution", "VARCHAR(64)");
        ensureColumn("conversion_tasks", "thumbnail_path", "TEXT");
        insertSettingIfMissing("downloadDir", defaultDownloadDir);
        insertSettingIfMissing("defaultResolution", "best");
        insertSettingIfMissing("maxConcurrency", "0");
        insertSettingIfMissing("noPlaylist", "true");
        insertSettingIfMissing("downloadThumbnail", "false");
        insertSettingIfMissing("cookiesFile", "");
        insertSettingIfMissing("cookiesFromBrowser", "");
        jdbcTemplate.update("UPDATE download_tasks SET status = 'canceled', error_message = '服务重启，之前排队中的任务未自动恢复', finished_at = ? WHERE status = 'queued'",
                Timestamp.from(Instant.now()));
        jdbcTemplate.update("UPDATE download_tasks SET status = 'failed', error_message = '服务重启，之前运行中的任务已停止', finished_at = ? WHERE status = 'running'",
                Timestamp.from(Instant.now()));
        jdbcTemplate.update("UPDATE download_tasks SET status = 'canceled', error_message = '服务重启，之前暂停的任务已取消', finished_at = ? WHERE status = 'paused'",
                Timestamp.from(Instant.now()));
        jdbcTemplate.update("UPDATE conversion_tasks SET status = 'failed', error_message = '服务重启，之前运行中的转换任务已停止', finished_at = ? WHERE status = 'running'",
                Timestamp.from(Instant.now()));
        migrateLegacyWorkspacePath();
    }

    private void insertSettingIfMissing(String key, String value) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM settings WHERE setting_key = ?", Integer.class, key);
        if (count == null || count == 0) {
            jdbcTemplate.update("INSERT INTO settings(setting_key, setting_value) VALUES(?, ?)", key, value);
        }
    }

    private void ensureColumn(String table, String column, String definition) {
        try {
            jdbcTemplate.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        } catch (Exception ignored) {
            // Existing installations already have the column.
        }
    }

    private void migrateLegacyWorkspacePath() {
        try {
            File current = new File(".").getCanonicalFile();
            if (!"VideoDown".equalsIgnoreCase(current.getName()) || current.getParentFile() == null) {
                return;
            }
            String oldPath = new File(current.getParentFile(), "YouDownSet").getAbsolutePath();
            String newPath = current.getAbsolutePath();
            replacePath(oldPath, newPath);
            replacePath(oldPath.replace('\\', '/'), newPath.replace('\\', '/'));
        } catch (Exception ignored) {
            // Path migration is best-effort and should never block startup.
        }
    }

    private void replacePath(String oldPath, String newPath) {
        replaceColumnPath("settings", "setting_value", oldPath, newPath);
        replaceColumnPath("download_tasks", "output_path", oldPath, newPath);
        replaceColumnPath("download_tasks", "cover_path", oldPath, newPath);
        replaceColumnPath("download_tasks", "save_dir", oldPath, newPath);
        replaceColumnPath("download_tasks", "log", oldPath, newPath);
        replaceColumnPath("video_records", "output_path", oldPath, newPath);
        replaceColumnPath("video_records", "cover_path", oldPath, newPath);
        replaceColumnPath("video_records", "save_dir", oldPath, newPath);
        replaceColumnPath("conversion_tasks", "log", oldPath, newPath);
        replaceColumnPath("conversion_tasks", "input_path", oldPath, newPath);
        replaceColumnPath("conversion_tasks", "output_path", oldPath, newPath);
        replaceColumnPath("conversion_tasks", "thumbnail_path", oldPath, newPath);
    }

    private void replaceColumnPath(String table, String column, String oldPath, String newPath) {
        jdbcTemplate.update("UPDATE " + table + " SET " + column + " = REPLACE(" + column + ", ?, ?) WHERE " + column + " IS NOT NULL", oldPath, newPath);
    }

    public AppSettings loadSettings() {
        AppSettings settings = new AppSettings();
        settings.setDownloadDir(getSetting("downloadDir", defaultDownloadDir));
        settings.setDefaultResolution(getSetting("defaultResolution", "best"));
        settings.setMaxConcurrency(parseInt(getSetting("maxConcurrency", "1"), 1));
        settings.setNoPlaylist(Boolean.parseBoolean(getSetting("noPlaylist", "true")));
        settings.setDownloadThumbnail(Boolean.parseBoolean(getSetting("downloadThumbnail", "false")));
        settings.setCookiesFile(getSetting("cookiesFile", ""));
        settings.setCookiesFromBrowser(getSetting("cookiesFromBrowser", ""));
        return settings;
    }

    public void saveSettings(AppSettings settings) {
        upsertSetting("downloadDir", settings.getDownloadDir());
        upsertSetting("defaultResolution", settings.getDefaultResolution());
        upsertSetting("maxConcurrency", Integer.toString(settings.getMaxConcurrency()));
        upsertSetting("noPlaylist", Boolean.toString(settings.isNoPlaylist()));
        upsertSetting("downloadThumbnail", Boolean.toString(settings.isDownloadThumbnail()));
        upsertSetting("cookiesFile", settings.getCookiesFile() == null ? "" : settings.getCookiesFile());
        upsertSetting("cookiesFromBrowser", settings.getCookiesFromBrowser() == null ? "" : settings.getCookiesFromBrowser());
    }

    private String getSetting(String key, String fallback) {
        List<String> values = jdbcTemplate.query("SELECT setting_value FROM settings WHERE setting_key = ?",
                (rs, rowNum) -> rs.getString(1), key);
        return values.isEmpty() ? fallback : values.get(0);
    }

    private void upsertSetting(String key, String value) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM settings WHERE setting_key = ?", Integer.class, key);
        if (count == null || count == 0) {
            jdbcTemplate.update("INSERT INTO settings(setting_key, setting_value) VALUES(?, ?)", key, value);
        } else {
            jdbcTemplate.update("UPDATE settings SET setting_value = ? WHERE setting_key = ?", value, key);
        }
    }

    public void insertTask(DownloadTask task) {
        jdbcTemplate.update("INSERT INTO download_tasks(id, url, platform, title, uploader, uploader_url, selected_resolution, status, progress_percent, speed, eta, output_path, cover_path, error_message, log, save_dir, subtitle_language, transcode_format, gpu_acceleration, download_thumbnail, no_playlist, duration_seconds, created_at, finished_at) " +
                        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                task.getId(), task.getUrl(), task.getPlatform(), task.getTitle(), task.getUploader(), task.getUploaderUrl(), task.getSelectedResolution(),
                task.getStatus(), task.getProgressPercent(), task.getSpeed(), task.getEta(), task.getOutputPath(), task.getCoverPath(),
                task.getErrorMessage(), task.getLog(), task.getSaveDir(), task.getSubtitleLanguage(), task.getTranscodeFormat(),
                task.isGpuAcceleration(), task.isDownloadThumbnail(), task.isNoPlaylist(), task.getDurationSeconds(), timestamp(task.getCreatedAt()), timestamp(task.getFinishedAt()));
    }

    public void updateTask(DownloadTask task) {
        jdbcTemplate.update("UPDATE download_tasks SET url = ?, platform = ?, title = ?, uploader = ?, uploader_url = ?, selected_resolution = ?, status = ?, progress_percent = ?, speed = ?, eta = ?, output_path = ?, cover_path = ?, error_message = ?, log = ?, save_dir = ?, subtitle_language = ?, transcode_format = ?, gpu_acceleration = ?, download_thumbnail = ?, no_playlist = ?, duration_seconds = ?, created_at = ?, finished_at = ? WHERE id = ?",
                task.getUrl(), task.getPlatform(), task.getTitle(), task.getUploader(), task.getUploaderUrl(), task.getSelectedResolution(), task.getStatus(),
                task.getProgressPercent(), task.getSpeed(), task.getEta(), task.getOutputPath(), task.getCoverPath(), task.getErrorMessage(),
                task.getLog(), task.getSaveDir(), task.getSubtitleLanguage(), task.getTranscodeFormat(), task.isGpuAcceleration(),
                task.isDownloadThumbnail(), task.isNoPlaylist(), task.getDurationSeconds(), timestamp(task.getCreatedAt()), timestamp(task.getFinishedAt()), task.getId());
    }

    public DownloadTask findTask(String id) {
        List<DownloadTask> tasks = jdbcTemplate.query("SELECT * FROM download_tasks WHERE id = ?", taskMapper(), id);
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    public List<DownloadTask> listTasks() {
        return jdbcTemplate.query("SELECT * FROM download_tasks ORDER BY created_at ASC", taskMapper());
    }

    public List<DownloadTask> listTasks(String statusGroup, String query, int page, int pageSize) {
        StringBuilder sql = new StringBuilder();
        List<Object> args = new ArrayList<Object>();
        sql.append("SELECT t.*, r.file_name AS record_file_name, r.file_extension AS record_file_extension, ");
        sql.append("r.file_size_bytes AS record_file_size_bytes, r.duration_seconds AS record_duration_seconds, ");
        sql.append("r.cover_path AS record_cover_path, r.downloaded_at AS record_downloaded_at ");
        sql.append("FROM download_tasks t LEFT JOIN video_records r ON r.task_id = t.id WHERE ");
        appendStatusPredicate(sql, args, statusGroup);
        appendSearchPredicate(sql, args, query);
        sql.append(" ORDER BY t.created_at ASC LIMIT ? OFFSET ?");
        args.add(Integer.valueOf(pageSize));
        args.add(Integer.valueOf(Math.max(0, (page - 1) * pageSize)));
        return jdbcTemplate.query(sql.toString(), args.toArray(), taskWithRecordMapper());
    }

    public long countTasks(String statusGroup, String query) {
        StringBuilder sql = new StringBuilder();
        List<Object> args = new ArrayList<Object>();
        sql.append("SELECT COUNT(*) FROM download_tasks t WHERE ");
        appendStatusPredicate(sql, args, statusGroup);
        appendSearchPredicate(sql, args, query);
        Long count = jdbcTemplate.queryForObject(sql.toString(), args.toArray(), Long.class);
        return count == null ? 0L : count.longValue();
    }

    public Map<String, Long> countTaskGroups(String query) {
        Map<String, Long> counts = new LinkedHashMap<String, Long>();
        counts.put("all", Long.valueOf(countTasks("all", query)));
        counts.put("in_progress", Long.valueOf(countTasks("in_progress", query)));
        counts.put("completed", Long.valueOf(countTasks("completed", query)));
        counts.put("failed", Long.valueOf(countTasks("failed", query)));
        return counts;
    }

    public List<DownloadTask> listQueuedTasks() {
        return jdbcTemplate.query("SELECT * FROM download_tasks WHERE status = 'queued' ORDER BY created_at ASC", taskMapper());
    }

    public void recordCompletedVideo(DownloadTask task) {
        if (task == null || task.getOutputPath() == null || task.getOutputPath().trim().isEmpty()) {
            return;
        }
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM video_records WHERE task_id = ?", Integer.class, task.getId());
        if (count != null && count > 0) {
            return;
        }

        File file = new File(task.getOutputPath());
        String fileName = file.getName();
        String extension = extension(fileName);
        long size = file.exists() && file.isFile() ? file.length() : 0L;
        Instant now = Instant.now();

        jdbcTemplate.update("INSERT INTO video_records(id, task_id, url, platform, title, uploader, uploader_url, selected_resolution, output_path, cover_path, file_name, file_extension, file_size_bytes, duration_seconds, save_dir, created_at, downloaded_at) " +
                        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), task.getId(), task.getUrl(), task.getPlatform(), task.getTitle(), task.getUploader(), task.getUploaderUrl(),
                task.getSelectedResolution(), task.getOutputPath(), task.getCoverPath(), fileName, extension, size, task.getDurationSeconds(), task.getSaveDir(),
                timestamp(task.getCreatedAt()), timestamp(task.getFinishedAt() == null ? now : task.getFinishedAt()));
    }

    public VideoRecord findVideoRecordByTaskId(String taskId) {
        List<VideoRecord> records = jdbcTemplate.query("SELECT * FROM video_records WHERE task_id = ?", videoRecordMapper(), taskId);
        return records.isEmpty() ? null : records.get(0);
    }

    public void deleteTask(String id) {
        jdbcTemplate.update("DELETE FROM video_records WHERE task_id = ?", id);
        jdbcTemplate.update("DELETE FROM download_tasks WHERE id = ?", id);
    }

    public List<VideoRecord> listVideoRecords() {
        return jdbcTemplate.query("SELECT * FROM video_records ORDER BY downloaded_at DESC", videoRecordMapper());
    }

    public List<VideoRecord> listVideoRecordsByPlatform(String platform) {
        return jdbcTemplate.query("SELECT * FROM video_records WHERE platform = ? ORDER BY downloaded_at DESC", videoRecordMapper(), platform);
    }

    public List<VideoRecord> searchVideoRecords(String query) {
        String pattern = "%" + query.toLowerCase() + "%";
        return jdbcTemplate.query("SELECT * FROM video_records WHERE " +
                "LOWER(COALESCE(title, '')) LIKE ? OR " +
                "LOWER(COALESCE(platform, '')) LIKE ? OR " +
                "LOWER(COALESCE(url, '')) LIKE ? OR " +
                "LOWER(COALESCE(file_name, '')) LIKE ? OR " +
                "LOWER(COALESCE(output_path, '')) LIKE ? " +
                "ORDER BY downloaded_at DESC", videoRecordMapper(), pattern, pattern, pattern, pattern, pattern);
    }

    public void insertConversionTask(ConversionTask task) {
        jdbcTemplate.update("INSERT INTO conversion_tasks(id, input_path, output_path, input_format, output_format, status, progress_percent, duration_seconds, input_file_size_bytes, file_size_bytes, resolution, thumbnail_path, error_message, log, created_at, finished_at) " +
                        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                task.getId(), task.getInputPath(), task.getOutputPath(), task.getInputFormat(), task.getOutputFormat(),
                task.getStatus(), task.getProgressPercent(), task.getDurationSeconds(), task.getInputFileSizeBytes(), task.getFileSizeBytes(),
                task.getResolution(), task.getThumbnailPath(), task.getErrorMessage(), task.getLog(), timestamp(task.getCreatedAt()), timestamp(task.getFinishedAt()));
    }

    public void updateConversionTask(ConversionTask task) {
        jdbcTemplate.update("UPDATE conversion_tasks SET input_path = ?, output_path = ?, input_format = ?, output_format = ?, status = ?, progress_percent = ?, duration_seconds = ?, input_file_size_bytes = ?, file_size_bytes = ?, resolution = ?, thumbnail_path = ?, error_message = ?, log = ?, created_at = ?, finished_at = ? WHERE id = ?",
                task.getInputPath(), task.getOutputPath(), task.getInputFormat(), task.getOutputFormat(), task.getStatus(),
                task.getProgressPercent(), task.getDurationSeconds(), task.getInputFileSizeBytes(), task.getFileSizeBytes(),
                task.getResolution(), task.getThumbnailPath(), task.getErrorMessage(), task.getLog(),
                timestamp(task.getCreatedAt()), timestamp(task.getFinishedAt()), task.getId());
    }

    public ConversionTask findConversionTask(String id) {
        List<ConversionTask> tasks = jdbcTemplate.query("SELECT * FROM conversion_tasks WHERE id = ?", conversionTaskMapper(), id);
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    public List<ConversionTask> listConversionTasks() {
        return jdbcTemplate.query("SELECT * FROM conversion_tasks ORDER BY created_at DESC", conversionTaskMapper());
    }

    public List<ConversionTask> listQueuedConversionTasks() {
        return jdbcTemplate.query("SELECT * FROM conversion_tasks WHERE status = 'queued' ORDER BY created_at ASC", conversionTaskMapper());
    }

    public void deleteConversionTask(String id) {
        jdbcTemplate.update("DELETE FROM conversion_tasks WHERE id = ?", id);
    }

    private RowMapper<ConversionTask> conversionTaskMapper() {
        return new RowMapper<ConversionTask>() {
            @Override
            public ConversionTask mapRow(ResultSet rs, int rowNum) throws SQLException {
                ConversionTask task = new ConversionTask();
                task.setId(rs.getString("id"));
                task.setInputPath(rs.getString("input_path"));
                task.setOutputPath(rs.getString("output_path"));
                task.setInputFormat(rs.getString("input_format"));
                task.setOutputFormat(rs.getString("output_format"));
                task.setStatus(rs.getString("status"));
                task.setProgressPercent(rs.getDouble("progress_percent"));
                task.setDurationSeconds(nullableLong(rs, "duration_seconds"));
                task.setInputFileSizeBytes(nullableLong(rs, "input_file_size_bytes"));
                task.setFileSizeBytes(nullableLong(rs, "file_size_bytes"));
                task.setResolution(rs.getString("resolution"));
                task.setThumbnailPath(rs.getString("thumbnail_path"));
                task.setErrorMessage(rs.getString("error_message"));
                task.setLog(rs.getString("log"));
                task.setCreatedAt(instant(rs.getTimestamp("created_at")));
                task.setFinishedAt(instant(rs.getTimestamp("finished_at")));
                return task;
            }
        };
    }

    private RowMapper<DownloadTask> taskMapper() {
        return new RowMapper<DownloadTask>() {
            @Override
            public DownloadTask mapRow(ResultSet rs, int rowNum) throws SQLException {
                DownloadTask task = new DownloadTask();
                task.setId(rs.getString("id"));
                task.setUrl(rs.getString("url"));
                task.setPlatform(rs.getString("platform"));
                task.setTitle(rs.getString("title"));
                task.setUploader(rs.getString("uploader"));
                task.setUploaderUrl(rs.getString("uploader_url"));
                task.setSelectedResolution(rs.getString("selected_resolution"));
                task.setStatus(rs.getString("status"));
                task.setProgressPercent(rs.getDouble("progress_percent"));
                task.setSpeed(rs.getString("speed"));
                task.setEta(rs.getString("eta"));
                task.setOutputPath(rs.getString("output_path"));
                task.setCoverPath(rs.getString("cover_path"));
                task.setErrorMessage(rs.getString("error_message"));
                task.setLog(rs.getString("log"));
                task.setSaveDir(rs.getString("save_dir"));
                task.setSubtitleLanguage(rs.getString("subtitle_language"));
                task.setTranscodeFormat(rs.getString("transcode_format"));
                task.setGpuAcceleration(rs.getBoolean("gpu_acceleration"));
                task.setDownloadThumbnail(rs.getBoolean("download_thumbnail"));
                task.setNoPlaylist(rs.getBoolean("no_playlist"));
                task.setDurationSeconds(nullableLong(rs, "duration_seconds"));
                task.setCreatedAt(instant(rs.getTimestamp("created_at")));
                task.setFinishedAt(instant(rs.getTimestamp("finished_at")));
                return task;
            }
        };
    }

    private RowMapper<DownloadTask> taskWithRecordMapper() {
        return new RowMapper<DownloadTask>() {
            @Override
            public DownloadTask mapRow(ResultSet rs, int rowNum) throws SQLException {
                DownloadTask task = taskMapper().mapRow(rs, rowNum);
                task.setFileName(rs.getString("record_file_name"));
                task.setFileExtension(rs.getString("record_file_extension"));
                task.setFileSizeBytes(rs.getLong("record_file_size_bytes"));
                if (task.getCoverPath() == null || task.getCoverPath().trim().isEmpty()) {
                    task.setCoverPath(rs.getString("record_cover_path"));
                }
                if (task.getDurationSeconds() == null) {
                    task.setDurationSeconds(nullableLong(rs, "record_duration_seconds"));
                }
                task.setDownloadedAt(instant(rs.getTimestamp("record_downloaded_at")));
                return task;
            }
        };
    }

    private RowMapper<VideoRecord> videoRecordMapper() {
        return new RowMapper<VideoRecord>() {
            @Override
            public VideoRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
                VideoRecord record = new VideoRecord();
                record.setId(rs.getString("id"));
                record.setTaskId(rs.getString("task_id"));
                record.setUrl(rs.getString("url"));
                record.setPlatform(rs.getString("platform"));
                record.setTitle(rs.getString("title"));
                record.setUploader(rs.getString("uploader"));
                record.setUploaderUrl(rs.getString("uploader_url"));
                record.setSelectedResolution(rs.getString("selected_resolution"));
                record.setOutputPath(rs.getString("output_path"));
                record.setCoverPath(rs.getString("cover_path"));
                record.setFileName(rs.getString("file_name"));
                record.setFileExtension(rs.getString("file_extension"));
                record.setFileSizeBytes(rs.getLong("file_size_bytes"));
                record.setDurationSeconds(nullableLong(rs, "duration_seconds"));
                record.setSaveDir(rs.getString("save_dir"));
                record.setCreatedAt(instant(rs.getTimestamp("created_at")));
                record.setDownloadedAt(instant(rs.getTimestamp("downloaded_at")));
                return record;
            }
        };
    }

    private String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int index = fileName.lastIndexOf('.');
        if (index < 0 || index == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(index + 1).toLowerCase();
    }

    private void appendStatusPredicate(StringBuilder sql, List<Object> args, String statusGroup) {
        String group = statusGroup == null || statusGroup.trim().isEmpty() ? "in_progress" : statusGroup.trim();
        if ("all".equals(group)) {
            sql.append("1 = 1");
        } else if ("completed".equals(group)) {
            sql.append("t.status = ?");
            args.add("completed");
        } else if ("failed".equals(group)) {
            sql.append("t.status IN (?, ?)");
            args.add("failed");
            args.add("canceled");
        } else {
            sql.append("t.status IN (?, ?, ?)");
            args.add("queued");
            args.add("running");
            args.add("paused");
        }
    }

    private void appendSearchPredicate(StringBuilder sql, List<Object> args, String query) {
        if (query == null || query.trim().isEmpty()) {
            return;
        }
        String pattern = "%" + query.trim().toLowerCase() + "%";
        sql.append(" AND (");
        sql.append("LOWER(COALESCE(t.title, '')) LIKE ? OR ");
        sql.append("LOWER(COALESCE(t.platform, '')) LIKE ? OR ");
        sql.append("LOWER(COALESCE(t.url, '')) LIKE ? OR ");
        sql.append("LOWER(COALESCE(t.status, '')) LIKE ? OR ");
        sql.append("LOWER(COALESCE(t.output_path, '')) LIKE ? OR ");
        sql.append("LOWER(COALESCE(t.error_message, '')) LIKE ?");
        sql.append(")");
        for (int i = 0; i < 6; i++) {
            args.add(pattern);
        }
    }

    private int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : Long.valueOf(value);
    }

    private Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
