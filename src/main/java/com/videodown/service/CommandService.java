package com.videodown.service;

import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class CommandService {
    public CommandResult run(List<String> command, long timeoutSeconds) {
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
            StreamCollector collector = new StreamCollector(process.getInputStream());
            Thread thread = new Thread(collector, "command-output");
            thread.setDaemon(true);
            thread.start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new CommandResult(-1, collector.getOutput(), "命令执行超时");
            }
            thread.join(1000);
            return new CommandResult(process.exitValue(), collector.getOutput(), null);
        } catch (Exception e) {
            if (process != null) {
                process.destroyForcibly();
            }
            return new CommandResult(-1, "", e.getMessage());
        }
    }

    public static class CommandResult {
        private final int exitCode;
        private final String output;
        private final String error;

        public CommandResult(int exitCode, String output, String error) {
            this.exitCode = exitCode;
            this.output = output;
            this.error = error;
        }

        public int getExitCode() {
            return exitCode;
        }

        public String getOutput() {
            return output;
        }

        public String getError() {
            return error;
        }
    }

    private static class StreamCollector implements Runnable {
        private final InputStream inputStream;
        private final List<String> lines = new ArrayList<String>();

        StreamCollector(InputStream inputStream) {
            this.inputStream = inputStream;
        }

        @Override
        public void run() {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, Charset.defaultCharset()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    synchronized (lines) {
                        lines.add(line);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        String getOutput() {
            synchronized (lines) {
                StringBuilder builder = new StringBuilder();
                for (String line : lines) {
                    builder.append(line).append(System.lineSeparator());
                }
                return builder.toString();
            }
        }
    }
}
