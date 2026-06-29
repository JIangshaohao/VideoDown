package com.videodown.service;

import com.videodown.model.DirectoryInfo;
import com.videodown.model.FileEntry;
import org.springframework.stereotype.Service;

import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class FileBrowseService {
    public List<FileEntry> browse(String path) {
        if (path == null || path.trim().isEmpty()) {
            File[] roots = File.listRoots();
            List<FileEntry> entries = new ArrayList<FileEntry>();
            if (roots != null) {
                for (File root : roots) {
                    entries.add(new FileEntry(root.getPath(), root.getAbsolutePath(), true));
                }
            }
            return entries;
        }

        File dir = new File(path);
        if (!dir.exists() || !dir.isDirectory()) {
            throw new IllegalArgumentException("路径不是有效目录: " + path);
        }
        File[] files = dir.listFiles();
        List<FileEntry> entries = new ArrayList<FileEntry>();
        if (dir.getParentFile() != null) {
            entries.add(new FileEntry("..", dir.getParentFile().getAbsolutePath(), true));
        }
        if (files == null) {
            return entries;
        }
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) {
                    return a.isDirectory() ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File file : files) {
            if (file.isDirectory() && !file.isHidden()) {
                entries.add(new FileEntry(file.getName(), file.getAbsolutePath(), true));
            }
        }
        return entries;
    }

    public DirectoryInfo info(String path) {
        File dir = resolveDirectory(path);
        DirectoryInfo info = new DirectoryInfo();
        info.setName(displayName(dir));
        info.setPath(dir.getAbsolutePath());
        info.setTotalSpaceBytes(dir.getTotalSpace());
        info.setUsableSpaceBytes(dir.getUsableSpace());
        info.setSubdirectories(children(dir));
        return info;
    }

    public DirectoryInfo createDirectory(String parentPath, String name) {
        File parent = resolveDirectory(parentPath);
        String safeName = name == null ? "" : name.trim();
        if (safeName.isEmpty()) {
            throw new IllegalArgumentException("文件夹名称不能为空");
        }
        if (safeName.contains("/") || safeName.contains("\\") || safeName.contains(":") ||
                safeName.contains("*") || safeName.contains("?") || safeName.contains("\"") ||
                safeName.contains("<") || safeName.contains(">") || safeName.contains("|")) {
            throw new IllegalArgumentException("文件夹名称包含非法字符");
        }
        File child = new File(parent, safeName);
        if (child.exists()) {
            if (!child.isDirectory()) {
                throw new IllegalArgumentException("同名文件已存在");
            }
            return info(child.getAbsolutePath());
        }
        if (!child.mkdirs()) {
            throw new IllegalArgumentException("无法创建文件夹: " + child.getAbsolutePath());
        }
        return info(child.getAbsolutePath());
    }

    public DirectoryInfo pickDirectory(String startPath) {
        if (isWindows()) {
            return pickDirectoryWithWindowsShell(startPath);
        }
        return pickDirectoryWithSwing(startPath);
    }

    public void openLocation(String path) {
        if (path == null || path.trim().isEmpty()) {
            throw new IllegalArgumentException("路径不能为空");
        }
        File target = new File(path);
        File openTarget = target;
        if (target.exists() && target.isFile()) {
            openTarget = target.getParentFile();
        }
        if (!target.exists()) {
            File parent = target.getParentFile();
            if (parent != null && parent.exists()) {
                openTarget = parent;
            } else {
                throw new IllegalArgumentException("路径不存在: " + path);
            }
        }
        try {
            if (isWindows()) {
                new ProcessBuilder("explorer.exe", openTarget.getAbsolutePath()).start();
                return;
            }
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(openTarget);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("打开文件夹失败: " + e.getMessage());
        }
    }

    public void openFile(String path) {
        if (path == null || path.trim().isEmpty()) {
            throw new IllegalArgumentException("路径不能为空");
        }
        File target = new File(path);
        if (!target.exists() || !target.isFile()) {
            throw new IllegalArgumentException("文件不存在: " + path);
        }
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(target);
                return;
            }
            if (isWindows()) {
                new ProcessBuilder("rundll32.exe", "url.dll,FileProtocolHandler", target.getAbsolutePath()).start();
                return;
            }
            throw new IllegalArgumentException("当前环境无法调用系统默认播放器");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("打开文件失败: " + e.getMessage());
        }
    }

    public List<FileEntry> pickFiles(String inputFormat) {
        if (isWindows()) {
            return pickFilesWithWindowsDialog(inputFormat);
        }
        return pickFilesWithSwing(inputFormat);
    }

    private DirectoryInfo pickDirectoryWithWindowsShell(String startPath) {
        String script = "$start=$env:VIDEODOWN_PICK_START;" +
                "$shell=New-Object -ComObject Shell.Application;" +
                "$folder=$shell.BrowseForFolder(0,'选择保存目录',0,$start);" +
                "if($folder){[Console]::OutputEncoding=[System.Text.Encoding]::UTF8; Write-Output $folder.Self.Path}";
        try {
            ProcessBuilder builder = new ProcessBuilder("powershell.exe", "-NoProfile", "-STA", "-Command", script);
            File start = startPath == null || startPath.trim().isEmpty() ? null : new File(startPath);
            if (start != null && start.exists()) {
                builder.environment().put("VIDEODOWN_PICK_START", start.isDirectory() ? start.getAbsolutePath() : start.getParent());
            }
            Process process = builder.start();
            String selected;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), Charset.forName("UTF-8")))) {
                selected = reader.readLine();
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new IllegalArgumentException("系统文件夹窗口退出码: " + exitCode);
            }
            if (selected == null || selected.trim().isEmpty()) {
                throw new IllegalArgumentException("未选择目录");
            }
            return info(selected.trim());
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("打开系统文件夹选择窗口失败: " + e.getMessage());
        }
    }

    private DirectoryInfo pickDirectoryWithSwing(String startPath) {
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalArgumentException("当前环境无法打开系统文件夹选择窗口");
        }
        final AtomicReference<File> selected = new AtomicReference<File>();
        final AtomicReference<Exception> error = new AtomicReference<Exception>();
        try {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    try {
                        JFileChooser chooser = new JFileChooser();
                        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                        chooser.setDialogTitle("选择保存目录");
                        chooser.setAcceptAllFileFilterUsed(false);
                        File start = startPath == null || startPath.trim().isEmpty() ? null : new File(startPath);
                        if (start != null && start.exists()) {
                            chooser.setCurrentDirectory(start.isDirectory() ? start : start.getParentFile());
                        }
                        int result = chooser.showOpenDialog(null);
                        if (result == JFileChooser.APPROVE_OPTION) {
                            selected.set(chooser.getSelectedFile());
                        }
                    } catch (Exception e) {
                        error.set(e);
                    }
                }
            });
        } catch (Exception e) {
            throw new IllegalArgumentException("打开系统文件夹选择窗口失败: " + e.getMessage());
        }
        if (error.get() != null) {
            throw new IllegalArgumentException("打开系统文件夹选择窗口失败: " + error.get().getMessage());
        }
        if (selected.get() == null) {
            throw new IllegalArgumentException("未选择目录");
        }
        return info(selected.get().getAbsolutePath());
    }

    private List<FileEntry> pickFilesWithWindowsDialog(String inputFormat) {
        String filter = powershellFilter(inputFormat);
        String script = "Add-Type -AssemblyName System.Windows.Forms;" +
                "$dialog=New-Object System.Windows.Forms.OpenFileDialog;" +
                "$dialog.Multiselect=$true;" +
                "$dialog.Title='选择视频文件';" +
                "$dialog.Filter=$env:VIDEODOWN_FILE_FILTER;" +
                "if($dialog.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK){" +
                "[Console]::OutputEncoding=[System.Text.Encoding]::UTF8; $dialog.FileNames}";
        try {
            ProcessBuilder builder = new ProcessBuilder("powershell.exe", "-NoProfile", "-STA", "-Command", script);
            builder.environment().put("VIDEODOWN_FILE_FILTER", filter);
            Process process = builder.start();
            List<FileEntry> entries = new ArrayList<FileEntry>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), Charset.forName("UTF-8")))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    File file = new File(line.trim());
                    if (file.exists() && file.isFile()) {
                        entries.add(new FileEntry(file.getName(), file.getAbsolutePath(), false));
                    }
                }
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new IllegalArgumentException("系统文件选择窗口退出码: " + exitCode);
            }
            return entries;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("打开系统文件选择窗口失败: " + e.getMessage());
        }
    }

    private List<FileEntry> pickFilesWithSwing(String inputFormat) {
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalArgumentException("当前环境无法打开系统文件选择窗口");
        }
        final AtomicReference<List<FileEntry>> selected = new AtomicReference<List<FileEntry>>();
        final AtomicReference<Exception> error = new AtomicReference<Exception>();
        try {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    try {
                        JFileChooser chooser = new JFileChooser();
                        chooser.setMultiSelectionEnabled(true);
                        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
                        chooser.setDialogTitle("选择视频文件");
                        chooser.setAcceptAllFileFilterUsed(true);
                        String[] extensions = fileExtensions(inputFormat);
                        chooser.setFileFilter(new FileNameExtensionFilter("视频文件", extensions));
                        int result = chooser.showOpenDialog(null);
                        List<FileEntry> entries = new ArrayList<FileEntry>();
                        if (result == JFileChooser.APPROVE_OPTION) {
                            for (File file : chooser.getSelectedFiles()) {
                                entries.add(new FileEntry(file.getName(), file.getAbsolutePath(), false));
                            }
                        }
                        selected.set(entries);
                    } catch (Exception e) {
                        error.set(e);
                    }
                }
            });
        } catch (Exception e) {
            throw new IllegalArgumentException("打开系统文件选择窗口失败: " + e.getMessage());
        }
        if (error.get() != null) {
            throw new IllegalArgumentException("打开系统文件选择窗口失败: " + error.get().getMessage());
        }
        return selected.get() == null ? new ArrayList<FileEntry>() : selected.get();
    }

    private String powershellFilter(String inputFormat) {
        String normalized = inputFormat == null ? "all" : inputFormat.trim().toLowerCase();
        if (!"all".equals(normalized) && normalized.matches("mp4|mkv|mov|webm|avi|flv|wmv|m4v")) {
            return normalized.toUpperCase() + " files (*." + normalized + ")|*." + normalized + "|All files (*.*)|*.*";
        }
        return "Video files (*.mp4;*.mkv;*.mov;*.webm;*.avi;*.flv;*.wmv;*.m4v)|*.mp4;*.mkv;*.mov;*.webm;*.avi;*.flv;*.wmv;*.m4v|All files (*.*)|*.*";
    }

    private String[] fileExtensions(String inputFormat) {
        String normalized = inputFormat == null ? "all" : inputFormat.trim().toLowerCase();
        if (!"all".equals(normalized) && normalized.matches("mp4|mkv|mov|webm|avi|flv|wmv|m4v")) {
            return new String[]{normalized};
        }
        return new String[]{"mp4", "mkv", "mov", "webm", "avi", "flv", "wmv", "m4v"};
    }

    private File resolveDirectory(String path) {
        if (path == null || path.trim().isEmpty()) {
            throw new IllegalArgumentException("路径不能为空");
        }
        File dir = new File(path);
        if (!dir.exists() || !dir.isDirectory()) {
            throw new IllegalArgumentException("路径不是有效目录: " + path);
        }
        return dir;
    }

    private String displayName(File dir) {
        String name = dir.getName();
        return name == null || name.trim().isEmpty() ? dir.getAbsolutePath() : name;
    }

    private List<FileEntry> children(File dir) {
        File[] files = dir.listFiles();
        List<FileEntry> entries = new ArrayList<FileEntry>();
        if (files == null) {
            return entries;
        }
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File file : files) {
            if (file.isDirectory() && !file.isHidden()) {
                entries.add(new FileEntry(file.getName(), file.getAbsolutePath(), true));
            }
        }
        return entries;
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
