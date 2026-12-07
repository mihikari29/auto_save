package com.minh.autosave.util;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ProcessExecutor {

    public record ProcessResult(int exitCode, String output, String errorOutput, boolean cancelled) {
        public boolean isSuccess() {
            return !cancelled && exitCode == 0;
        }
    }

    private static final long POLL_INTERVAL_MILLIS = 250;
    private static final long TERMINATION_TIMEOUT_SECONDS = 5;
    private static final Pattern YT_DLP_PROGRESS_PATTERN = Pattern.compile(
            "\\[download\\]\\s+(\\d+(?:\\.\\d+)?)%"
    );

    // Mỗi tác vụ có một ProcessExecutor dùng chung cho quét, tải và ghép.
    private volatile boolean cancelled;

    public ProcessResult execute(
            List<String> command,
            File workingDir,
            Consumer<String> lineConsumer,
            DoubleConsumer progressConsumer
    ) throws IOException, InterruptedException {
        return execute(command, workingDir, lineConsumer, progressConsumer, true);
    }

    public ProcessResult executeWithSeparateError(List<String> command) throws IOException, InterruptedException {
        return execute(command, null, null, null, false);
    }

    private ProcessResult execute(
            List<String> command,
            File workingDir,
            Consumer<String> lineConsumer,
            DoubleConsumer progressConsumer,
            boolean mergeErrorStream
    ) throws IOException, InterruptedException {
        if (cancelled) {
            return new ProcessResult(-1, "", "", true);
        }
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }

        Process process = new ProcessBuilder(command)
                .directory(workingDir)
                .redirectErrorStream(mergeErrorStream)
                .start();
        Set<ProcessHandle> descendants = new HashSet<>();
        CompletableFuture<String> stdout = CompletableFuture.completedFuture("");
        CompletableFuture<String> stderr = CompletableFuture.completedFuture("");
        boolean finished = false;

        try (InputStream outputStream = process.getInputStream(); InputStream errorStream = process.getErrorStream()) {
            try {
                process.getOutputStream().close();
                stdout = captureOutput(outputStream, lineConsumer, progressConsumer);
                if (!mergeErrorStream) {
                    stderr = captureOutput(errorStream, null, null);
                }

                while (!cancelled) {
                    if (process.waitFor(POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS)) {
                        try {
                            String output = stdout.get(POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
                            String errorOutput = stderr.get(POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
                            if (!cancelled) {
                                finished = true;
                                return new ProcessResult(process.exitValue(), output, errorOutput, false);
                            }
                        } catch (TimeoutException ignored) {
                            // Tiến trình con có thể vẫn đang giữ đầu ghi của pipe.
                        }
                    } else {
                        descendants.removeIf(child -> !child.isAlive());
                        process.descendants().forEach(descendants::add);
                        if (stdout.isCompletedExceptionally()) {
                            stdout.get();
                        }
                        if (stderr.isCompletedExceptionally()) {
                            stderr.get();
                        }
                    }
                }
                return new ProcessResult(-1, "", "", true);
            } catch (ExecutionException e) {
                throw new IOException("Không thể đọc đầu ra của tiến trình: " + command.get(0), e.getCause());
            } finally {
                if (!finished) {
                    terminateProcessTree(process, descendants);
                }
            }
        } finally {
            // Chờ callback đọc dòng hoàn tất trước khi luồng gọi đổi trạng thái hoặc dọn file.
            CompletableFuture.allOf(stdout, stderr).handle((output, failure) -> null).join();
        }
    }

    public void cancelAll() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    private CompletableFuture<String> captureOutput(
            InputStream stream, Consumer<String> lineConsumer, DoubleConsumer progressConsumer
    ) {
        CompletableFuture<String> result = new CompletableFuture<>();
        Thread readerThread = new Thread(() -> {
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append('\n');
                    if (cancelled) {
                        continue;
                    }
                    if (lineConsumer != null) {
                        lineConsumer.accept(line);
                    }
                    if (progressConsumer != null) {
                        Matcher matcher = YT_DLP_PROGRESS_PATTERN.matcher(line);
                        if (matcher.find()) {
                            progressConsumer.accept(Double.parseDouble(matcher.group(1)));
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                result.completeExceptionally(e);
                return;
            }
            result.complete(output.toString());
        }, "AutoSave-Process-Output");
        readerThread.setDaemon(true);
        readerThread.start();
        return result;
    }

    private void terminateProcessTree(Process process, Set<ProcessHandle> descendants) throws IOException {
        process.descendants().forEach(descendants::add);
        // Dừng tiến trình cha trước để nó không khởi chạy thêm tiến trình con.
        process.destroyForcibly();
        for (ProcessHandle child : List.copyOf(descendants)) {
            child.descendants().forEach(descendants::add);
        }
        descendants.forEach(ProcessHandle::destroyForcibly);
        descendants.add(process.toHandle());

        CompletableFuture<?>[] exits = descendants.stream()
                .filter(ProcessHandle::isAlive)
                .map(ProcessHandle::onExit)
                .toArray(CompletableFuture<?>[]::new);
        try {
            CompletableFuture.allOf(exits).orTimeout(TERMINATION_TIMEOUT_SECONDS, TimeUnit.SECONDS).join();
        } catch (CompletionException e) {
            throw new IOException("Không thể dừng toàn bộ tiến trình con.", e.getCause());
        }
    }
}
