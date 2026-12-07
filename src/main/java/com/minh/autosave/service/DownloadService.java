package com.minh.autosave.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import com.minh.autosave.config.AppConfig;
import com.minh.autosave.model.DownloadFormat;
import com.minh.autosave.model.DownloadStatus;
import com.minh.autosave.model.PlaylistInfo;
import com.minh.autosave.model.TrackItem;
import com.minh.autosave.util.FileNameSanitizer;
import com.minh.autosave.util.LocalFiles;
import com.minh.autosave.util.ProcessExecutor;

public class DownloadService {

    private static final String TEMPORARY_MEDIA_NAME = "media";
    private static final String PLAYLIST_ID_FILE = ".autosave-playlist-id";
    private final ProcessExecutor processExecutor;

    public DownloadService(ProcessExecutor processExecutor) {
        this.processExecutor = processExecutor;
    }

    public Path resolveTargetDirectory(String baseSaveDir, PlaylistInfo playlistInfo) throws IOException {
        Path rootDir = LocalFiles.createSaveDirectory(baseSaveDir);
        if (!playlistInfo.isPlaylist()) {
            return rootDir;
        }

        String playlistId = playlistInfo.getPlaylistId();
        if (playlistId.isBlank()) {
            Path directory = rootDir.resolve(playlistInfo.getSanitizedTitle());
            Files.createDirectories(directory);
            return ensureRealDirectory(directory);
        }

        String suffix = FileNameSanitizer.sanitize(playlistId);
        for (int duplicate = 1; ; duplicate++) {
            String folderName = duplicate == 1
                    ? playlistInfo.getSanitizedTitle()
                    : playlistInfo.getSanitizedTitle() + " [" + suffix
                            + (duplicate == 2 ? "" : " " + duplicate) + "]";
            Path directory = rootDir.resolve(folderName);
            try {
                Files.createDirectory(directory);
            } catch (java.nio.file.FileAlreadyExistsException ignored) {
                // Reuse a folder marked for this playlist, or try the next unique name.
            }
            ensureRealDirectory(directory);

            Path marker = directory.resolve(PLAYLIST_ID_FILE);
            if (Files.isRegularFile(marker) && Files.readString(marker).equals(playlistId)) {
                return directory;
            }
            if (Files.exists(marker)) {
                continue;
            }
            try {
                Files.writeString(marker, playlistId, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                return directory;
            } catch (java.nio.file.FileAlreadyExistsException ignored) {
                if (Files.isRegularFile(marker) && Files.readString(marker).equals(playlistId)) {
                    return directory;
                }
            }
        }
    }

    private Path ensureRealDirectory(Path directory) throws IOException {
        if (!directory.equals(directory.toRealPath())) {
            throw new IOException("Playlist path resolves outside its intended directory: " + directory);
        }
        return directory;
    }

    public void downloadAll(
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            DownloadFormat format,
            Consumer<TrackItem> onTrackUpdated,
            Consumer<String> logger
    ) throws IOException, InterruptedException {
        downloadAll(playlistInfo, targetDirectory, format, AppConfig.AUDIO_BITRATE, false, true,
                onTrackUpdated, logger);
    }

    public void downloadAll(
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            boolean skipExisting,
            Consumer<TrackItem> onTrackUpdated,
            Consumer<String> logger
    ) throws IOException, InterruptedException {
        DownloadPlan plan = createDownloadPlan(playlistInfo, targetDirectory, format, audioBitrate,
                embedThumbnail, skipExisting, logger);
        downloadAll(plan, onTrackUpdated, logger);
    }

    public DownloadPlan createDownloadPlan(
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            boolean skipExisting,
            Consumer<String> logger
    ) throws IOException, InterruptedException {
        Path directory = targetDirectory.toAbsolutePath().normalize();
        DownloadHistoryStore historyStore = new DownloadHistoryStore(directory);
        if (historyStore.recoveredFromCorruptFile()) {
            log(logger, "Lịch sử tải xuống bị hỏng; sẽ được tạo lại sau khi hoàn tất lượt tải.");
        }

        List<TrackItem> tracks = List.copyOf(playlistInfo.getTracks());
        Map<String, TrackItem> firstByIdentity = new HashMap<>();
        Map<TrackItem, PlannedFile> existingFiles = new IdentityHashMap<>();
        List<DuplicateTrack> duplicates = new ArrayList<>();
        int unavailableCount = 0;

        for (TrackItem track : tracks) {
            if (processExecutor.isCancelled()) {
                throw new InterruptedException("Đã dừng khi lập kế hoạch tải.");
            }
            if (track.getStatus() == DownloadStatus.SKIPPED) {
                unavailableCount++;
                continue;
            }

            String identity = trackIdentity(track);
            TrackItem first = identity.isBlank() ? null : firstByIdentity.putIfAbsent(identity, track);
            if (first != null) {
                duplicates.add(new DuplicateTrack(track, first));
                continue;
            }

            if (skipExisting) {
                Path reusableFile = findExistingDownload(track, playlistInfo, directory, format,
                        audioBitrate, embedThumbnail, historyStore);
                if (processExecutor.isCancelled()) {
                    throw new InterruptedException("Đã dừng khi kiểm tra các tệp đã tải.");
                }
                if (reusableFile != null) {
                    existingFiles.put(track, PlannedFile.capture(reusableFile));
                }
            }
        }

        return new DownloadPlan(playlistInfo, directory, format, audioBitrate, embedThumbnail,
                skipExisting, historyStore, existingFiles, duplicates, unavailableCount);
    }

    public void downloadAll(
            DownloadPlan plan,
            Consumer<TrackItem> onTrackUpdated,
            Consumer<String> logger
    ) throws IOException, InterruptedException {
        plan.markDuplicateTracksSkipped();
        PlaylistInfo playlistInfo = plan.playlistInfo;
        Path directory = plan.targetDirectory;
        DownloadFormat format = plan.format;
        String audioBitrate = plan.audioBitrate;
        boolean embedThumbnail = plan.embedThumbnail;
        boolean skipExisting = plan.skipExisting;
        DownloadHistoryStore historyStore = plan.historyStore;
        List<TrackItem> tracks = List.copyOf(playlistInfo.getTracks());
        if (tracks.isEmpty()) {
            return;
        }
        int workerCount = Math.min(tracks.size(), AppConfig.MAX_CONCURRENT_DOWNLOADS);
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        AtomicInteger nextTrack = new AtomicInteger();
        List<Future<?>> workers = new ArrayList<>(workerCount);

        try {
            for (int i = 0; i < workerCount; i++) {
                workers.add(executor.submit(() -> {
                    while (!processExecutor.isCancelled()) {
                        int row = nextTrack.getAndIncrement();
                        if (row >= tracks.size()) {
                            return;
                        }

                        TrackItem track = tracks.get(row);
                        if (track.getStatus() == DownloadStatus.SKIPPED
                                || track.getStatus() == DownloadStatus.DUPLICATE) {
                            log(logger, String.format("[Bỏ qua] #%d %s - %s",
                                    track.getIndex(), track.getOriginalTitle(), track.getErrorMessage()));
                            notifyTrackUpdate(onTrackUpdated, track);
                        } else {
                            downloadSingleTrack(track, playlistInfo, directory, format, audioBitrate,
                                    embedThumbnail, skipExisting, plan.existingFiles.get(track),
                                    historyStore, onTrackUpdated, logger);
                        }
                    }
                }));
            }
            for (Future<?> worker : workers) {
                worker.get();
            }
        } catch (InterruptedException e) {
            processExecutor.cancelAll();
            throw e;
        } catch (ExecutionException e) {
            throw new IOException("Luồng tải gặp lỗi: " + e.getCause().getMessage(), e.getCause());
        } finally {
            executor.shutdown();
            awaitWorkerExit(executor);
            if (processExecutor.isCancelled()) {
                for (TrackItem track : tracks) {
                    if (track.getStatus() == DownloadStatus.WAITING) {
                        track.setStatus(DownloadStatus.CANCELLED);
                        notifyTrackUpdate(onTrackUpdated, track);
                    }
                }
            }
        }
    }

    private void awaitWorkerExit(ExecutorService executor) {
        boolean interrupted = false;
        while (!executor.isTerminated()) {
            try {
                executor.awaitTermination(1, TimeUnit.DAYS);
            } catch (InterruptedException e) {
                interrupted = true;
                processExecutor.cancelAll();
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void downloadSingleTrack(
            TrackItem track,
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            boolean skipExisting,
            PlannedFile plannedFile,
            DownloadHistoryStore historyStore,
            Consumer<TrackItem> onTrackUpdated,
            Consumer<String> logger
    ) {
        Path workDirectory = null;
        try {
            if (processExecutor.isCancelled()) {
                track.setStatus(DownloadStatus.CANCELLED);
                return;
            }
            String extension = format.getExtension();
            Path destination = resolveDestination(track, playlistInfo, targetDirectory, format);
            String fileName = destination.getFileName().toString();
            Path previousDownload = null;
            if (skipExisting) {
                previousDownload = plannedFile != null && plannedFile.matchesCurrentFile()
                        ? plannedFile.path()
                        : findExistingDownload(track, playlistInfo, targetDirectory, format,
                                audioBitrate, embedThumbnail, historyStore);
            }
            if (processExecutor.isCancelled()) {
                track.setStatus(DownloadStatus.CANCELLED);
                return;
            }
            if (previousDownload != null) {
                resumeExistingTrack(track, format, audioBitrate, embedThumbnail,
                        previousDownload, destination, historyStore, onTrackUpdated, logger);
                return;
            }

            track.setOutputFilePath(null);
            track.setErrorMessage(null);
            track.setProgress(0.0);
            track.setStatus(DownloadStatus.DOWNLOADING);
            notifyTrackUpdate(onTrackUpdated, track);

            workDirectory = Files.createTempDirectory(targetDirectory, ".download-");
            Path temporaryMedia = workDirectory.resolve(TEMPORARY_MEDIA_NAME + "." + extension);

            log(logger, String.format("[Bắt đầu] #%d: %s", track.getIndex(), track.getOriginalTitle()));
            ProcessExecutor.ProcessResult result = processExecutor.execute(
                    buildDownloadCommand(track.getUrl(), format, audioBitrate, embedThumbnail),
                    workDirectory.toFile(),
                    line -> {
                        if (track.getStatus() == DownloadStatus.DOWNLOADING
                                && (line.startsWith("[ExtractAudio]") || line.startsWith("[Merger]")
                                    || line.startsWith("[Fixup") || line.startsWith("[VideoRemuxer]"))) {
                            track.setStatus(DownloadStatus.CONVERTING);
                            notifyTrackUpdate(onTrackUpdated, track);
                        }
                    },
                    percent -> {
                        track.setProgress(percent);
                        notifyTrackUpdate(onTrackUpdated, track);
                    }
            );

            if (result.cancelled() || processExecutor.isCancelled()) {
                track.setStatus(DownloadStatus.CANCELLED);
                return;
            }
            if (!result.isSuccess()) {
                throw new IOException(extractLastErrorLine(result));
            }
            if (!Files.isRegularFile(temporaryMedia, LinkOption.NOFOLLOW_LINKS) || Files.size(temporaryMedia) == 0) {
                throw new IOException("yt-dlp không tạo file " + extension.toUpperCase(Locale.ROOT) + " hợp lệ.");
            }

            moveReplacing(temporaryMedia, destination);
            recordHistory(historyStore, track, format, audioBitrate, embedThumbnail, destination, logger);
            track.setOutputFilePath(destination.toString());
            track.setProgress(100.0);
            track.setStatus(DownloadStatus.COMPLETED);
            log(logger, String.format("[Hoàn tất] #%d: %s", track.getIndex(), fileName));
        } catch (InterruptedException e) {
            processExecutor.cancelAll();
            Thread.currentThread().interrupt();
            track.setStatus(DownloadStatus.CANCELLED);
        } catch (IOException | RuntimeException e) {
            log(logger, String.format("[Lỗi] #%d (%s): %s",
                    track.getIndex(), track.getOriginalTitle(), e.getMessage()));
            if (processExecutor.isCancelled()) {
                track.setStatus(DownloadStatus.CANCELLED);
            } else {
                track.setErrorMessage(e.getMessage());
                track.setStatus(DownloadStatus.FAILED);
            }
        } finally {
            if (workDirectory != null) {
                try {
                    LocalFiles.deleteTemporaryDirectory(workDirectory);
                } catch (IOException e) {
                    log(logger, "Không thể dọn thư mục tải tạm " + workDirectory + ": " + e.getMessage());
                }
            }
            notifyTrackUpdate(onTrackUpdated, track);
        }
    }

    private void resumeExistingTrack(
            TrackItem track,
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            Path previousDownload,
            Path destination,
            DownloadHistoryStore historyStore,
            Consumer<TrackItem> onTrackUpdated,
            Consumer<String> logger
    ) throws IOException {
        track.setOutputFilePath(null);
        track.setErrorMessage(null);
        track.setStatus(DownloadStatus.DOWNLOADING);
        notifyTrackUpdate(onTrackUpdated, track);
        if (!previousDownload.toAbsolutePath().normalize().equals(destination.toAbsolutePath().normalize())) {
            Path temporaryDirectory = Files.createTempDirectory(destination.getParent(), ".download-resume-");
            try {
                Path stagedCopy = temporaryDirectory.resolve("media." + format.getExtension());
                Files.copy(previousDownload, stagedCopy, StandardCopyOption.REPLACE_EXISTING);
                moveReplacing(stagedCopy, destination);
            } finally {
                try {
                    LocalFiles.deleteTemporaryDirectory(temporaryDirectory);
                } catch (IOException e) {
                    log(logger, "Không thể dọn thư mục khôi phục tạm " + temporaryDirectory + ": "
                            + e.getMessage());
                }
            }
        }
        recordHistory(historyStore, track, format, audioBitrate, embedThumbnail, destination, logger);
        track.setOutputFilePath(destination.toString());
        track.setProgress(100);
        track.setStatus(DownloadStatus.COMPLETED);
        log(logger, String.format("[Đã có sẵn] #%d: %s", track.getIndex(), destination.getFileName()));
        notifyTrackUpdate(onTrackUpdated, track);
    }

    private boolean isUsableFile(Path file) {
        try {
            return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) > 0;
        } catch (IOException e) {
            return false;
        }
    }

    private Path findExistingDownload(
            TrackItem track,
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            DownloadHistoryStore historyStore
    ) throws IOException, InterruptedException {
        Path previousDownload = historyStore.find(track, format, audioBitrate, embedThumbnail);
        Path destination = resolveDestination(track, playlistInfo, targetDirectory, format);
        if (previousDownload == null
                && (format != DownloadFormat.MP3
                        || (audioBitrate.equalsIgnoreCase(AppConfig.AUDIO_BITRATE) && !embedThumbnail))
                && isUsableFile(destination)) {
            previousDownload = destination;
        }
        if (previousDownload != null && !hasValidMedia(previousDownload, format)) {
            return null;
        }
        return previousDownload;
    }

    private Path resolveDestination(
            TrackItem track,
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            DownloadFormat format
    ) {
        String extension = format.getExtension();
        String fileName = playlistInfo.isPlaylist()
                ? FileNameSanitizer.formatIndexedFileName(
                        track.getIndex(), playlistInfo.getTotalTracks(), track.getOriginalTitle(), extension)
                : track.getSanitizedTitle() + "." + extension;
        return targetDirectory.resolve(fileName);
    }

    private String trackIdentity(TrackItem track) {
        String videoId = track.getVideoId() == null ? "" : track.getVideoId().strip();
        if (!videoId.isBlank()) {
            return "id:" + videoId;
        }
        String url = track.getUrl() == null ? "" : track.getUrl().strip();
        return url.isBlank() ? "" : "url:" + url;
    }

    private boolean hasValidMedia(Path file, DownloadFormat format) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                AppConfig.FFmpeg_PATH, "-nostdin", "-hide_banner", "-loglevel", "error", "-i", file.toString()));
        command.addAll(format == DownloadFormat.MP3
                ? List.of("-frames:a", "1")
                : List.of("-frames:v", "1"));
        command.addAll(List.of("-f", "null", "-"));
        ProcessExecutor.ProcessResult result = processExecutor.execute(command, null, null, null);
        return !processExecutor.isCancelled() && !result.cancelled() && result.isSuccess();
    }

    private void recordHistory(
            DownloadHistoryStore historyStore,
            TrackItem track,
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            Path output,
            Consumer<String> logger
    ) {
        try {
            historyStore.record(track, format, audioBitrate, embedThumbnail, output);
        } catch (IOException e) {
            log(logger, "Không thể lưu lịch sử tải xuống: " + e.getMessage());
        }
    }

    private void moveReplacing(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private List<String> buildDownloadCommand(
            String videoUrl, DownloadFormat format, String audioBitrate, boolean embedThumbnail
    ) {
        List<String> command = new ArrayList<>(List.of(
                AppConfig.YT_DLP_PATH, "--ignore-config", "--encoding", "utf-8",
                "--ffmpeg-location", AppConfig.FFmpeg_PATH, "--no-playlist", "--newline", "--no-warnings",
                "--add-metadata", "-o", TEMPORARY_MEDIA_NAME + ".%(ext)s"
        ));

        if (format == DownloadFormat.MP3) {
            command.addAll(List.of("-f", "bestaudio/best", "-x", "--audio-format", "mp3",
                    "--audio-quality", audioBitrate));
            if (embedThumbnail) {
                command.add("--embed-thumbnail");
                command.add("--convert-thumbnails");
                command.add("jpg");
            }
        } else {
            command.addAll(List.of("-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best",
                    "--merge-output-format", "mp4", "--remux-video", "mp4"));
        }

        command.addAll(List.of("--", videoUrl));
        return command;
    }

    private String extractLastErrorLine(ProcessExecutor.ProcessResult result) {
        String lastLine = "";
        String[] lines = result.output().split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].strip();
            if (line.startsWith("ERROR:")) {
                return line;
            }
            if (lastLine.isEmpty()) {
                lastLine = line;
            }
        }
        return lastLine.isEmpty() ? "yt-dlp trả về mã lỗi " + result.exitCode() + "." : lastLine;
    }

    private void notifyTrackUpdate(Consumer<TrackItem> callback, TrackItem track) {
        if (callback != null) {
            callback.accept(track);
        }
    }

    private void log(Consumer<String> logger, String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }

    public static final class DownloadPlan {

        private final PlaylistInfo playlistInfo;
        private final Path targetDirectory;
        private final DownloadFormat format;
        private final String audioBitrate;
        private final boolean embedThumbnail;
        private final boolean skipExisting;
        private final DownloadHistoryStore historyStore;
        private final Map<TrackItem, PlannedFile> existingFiles;
        private final List<DuplicateTrack> duplicateTracks;
        private final int unavailableCount;

        private DownloadPlan(
                PlaylistInfo playlistInfo,
                Path targetDirectory,
                DownloadFormat format,
                String audioBitrate,
                boolean embedThumbnail,
                boolean skipExisting,
                DownloadHistoryStore historyStore,
                Map<TrackItem, PlannedFile> existingFiles,
                List<DuplicateTrack> duplicateTracks,
                int unavailableCount
        ) {
            this.playlistInfo = playlistInfo;
            this.targetDirectory = targetDirectory;
            this.format = format;
            this.audioBitrate = audioBitrate;
            this.embedThumbnail = embedThumbnail;
            this.skipExisting = skipExisting;
            this.historyStore = historyStore;
            Map<TrackItem, PlannedFile> copy = new IdentityHashMap<>();
            copy.putAll(existingFiles);
            this.existingFiles = Collections.unmodifiableMap(copy);
            this.duplicateTracks = List.copyOf(duplicateTracks);
            this.unavailableCount = unavailableCount;
        }

        public Path getTargetDirectory() {
            return targetDirectory;
        }

        public int getTotalTrackCount() {
            return playlistInfo.getTotalTracks();
        }

        public int getUnavailableCount() {
            return unavailableCount;
        }

        public List<DuplicateTrack> getDuplicateTracks() {
            return duplicateTracks;
        }

        public int getAlreadyDownloadedCount() {
            return existingFiles.size();
        }

        public int getPlannedDownloadCount() {
            return Math.max(0, getTotalTrackCount() - unavailableCount
                    - duplicateTracks.size() - existingFiles.size());
        }

        public int getUniqueAvailableCount() {
            return Math.max(0, getTotalTrackCount() - unavailableCount - duplicateTracks.size());
        }

        public void markDuplicateTracksSkipped() {
            for (DuplicateTrack duplicate : duplicateTracks) {
                TrackItem track = duplicate.duplicate();
                track.setErrorMessage("Trùng video với mục #" + duplicate.firstOccurrence().getIndex()
                        + "; đã bỏ qua mục lặp.");
                track.setProgress(100.0);
                track.setStatus(DownloadStatus.DUPLICATE);
            }
        }
    }

    public record DuplicateTrack(TrackItem duplicate, TrackItem firstOccurrence) {
    }

    private record PlannedFile(Path path, long size, FileTime lastModifiedTime) {

        private static PlannedFile capture(Path path) throws IOException {
            Path normalized = path.toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Tệp đã tải không còn hợp lệ: " + normalized);
            }
            long size = Files.size(normalized);
            if (size <= 0) {
                throw new IOException("Tệp đã tải đang rỗng: " + normalized);
            }
            return new PlannedFile(normalized, size, Files.getLastModifiedTime(normalized, LinkOption.NOFOLLOW_LINKS));
        }

        private boolean matchesCurrentFile() {
            try {
                return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && Files.size(path) == size
                        && Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).equals(lastModifiedTime);
            } catch (IOException e) {
                return false;
            }
        }
    }
}
