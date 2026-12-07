package com.minh.autosave.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.minh.autosave.config.AppConfig;
import com.minh.autosave.model.DownloadStatus;
import com.minh.autosave.model.PlaylistInfo;
import com.minh.autosave.model.TrackItem;
import com.minh.autosave.util.LocalFiles;
import com.minh.autosave.util.ProcessExecutor;

public class AudioMergeService {

    private static final Pattern OUTPUT_TIME = Pattern.compile("(?m)^out_time_us=(\\d+)$");
    private static final Pattern ATTACHED_PICTURE = Pattern.compile(
            "(?m)^\\h*Stream #0:(\\d+)[^\\r\\n]*: Video:[^\\r\\n]*\\(attached pic\\)"
    );

    private final ProcessExecutor processExecutor;

    public AudioMergeService(ProcessExecutor processExecutor) {
        this.processExecutor = processExecutor;
    }

    public Path mergePlaylistMp3(
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            boolean deleteIndividualFilesAfterMerge,
            Consumer<String> logger
    ) throws IOException, InterruptedException {
        return mergePlaylistMp3(playlistInfo, targetDirectory, deleteIndividualFilesAfterMerge,
                AppConfig.AUDIO_BITRATE, logger);
    }

    public Path mergePlaylistMp3(
            PlaylistInfo playlistInfo,
            Path targetDirectory,
            boolean deleteIndividualFilesAfterMerge,
            String audioBitrate,
            Consumer<String> logger
    ) throws IOException, InterruptedException {
        checkCancelled();
        if (!playlistInfo.isPlaylist()) {
            return null;
        }

        Path directory = LocalFiles.resolveSaveDirectory(targetDirectory.toString());
        List<TrackItem> completedTracks = playlistInfo.getTracks().stream()
                .filter(track -> track.getStatus() == DownloadStatus.COMPLETED && track.getOutputFilePath() != null)
                .filter(track -> isPlaylistMp3(directory, Path.of(track.getOutputFilePath())))
                .sorted(Comparator.comparingInt(TrackItem::getIndex))
                .toList();

        if (completedTracks.isEmpty()) {
            log(logger, "Playlist chưa có file MP3 hoàn tất để ghép.");
            return null;
        }

        Path mergedOutputPath = resolveMergedOutput(directory, playlistInfo, completedTracks);
        Path tracklistOutputPath = directory.resolve("tracklist.txt");
        Path workDirectory = Files.createTempDirectory(directory, ".merge-");
        try {
            log(logger, String.format("Đang chuẩn bị ghép %d file MP3...", completedTracks.size()));
            Path concatListPath = workDirectory.resolve("concat_list.txt");
            Path metadataPath = workDirectory.resolve("ffmetadata.txt");
            Path coverPath = workDirectory.resolve("cover.jpg");
            Path stagedAudio = workDirectory.resolve("merged.mp3");
            Path stagedTracklist = workDirectory.resolve("tracklist.txt");

            StringBuilder concatList = new StringBuilder("ffconcat version 1.0\n");
            StringBuilder metadata = new StringBuilder(";FFMETADATA1\n")
                    .append("title=").append(escapeMetadata(singleLine(playlistInfo.getTitle()))).append('\n');
            List<String> tracklistLines = new ArrayList<>();
            boolean hasCover = false;
            long elapsedMicros = 0;
            long startMillis = 0;
            for (int i = 0; i < completedTracks.size(); i++) {
                checkCancelled();
                TrackItem track = completedTracks.get(i);
                Path mp3Path = Path.of(track.getOutputFilePath()).toAbsolutePath().normalize();
                String segmentName = "track-" + (i + 1) + ".wav";
                Path segment = workDirectory.resolve(segmentName);
                ProcessExecutor.ProcessResult prepared = prepareAudio(mp3Path, segment);
                long durationMicros = readDurationMicros(prepared.output(), mp3Path);
                if (!hasCover && extractCover(mp3Path, coverPath, prepared.errorOutput(), logger)) {
                    hasCover = true;
                    log(logger, "Dùng ảnh bìa từ bài #" + track.getIndex() + ".");
                }

                elapsedMicros += durationMicros;
                long endMillis = Math.max(startMillis + 1, Math.round(elapsedMicros / 1000.0));
                String title = singleLine(track.getOriginalTitle());
                concatList.append("file '").append(segmentName).append("'\n")
                        .append("duration ").append(BigDecimal.valueOf(durationMicros, 6).toPlainString()).append('\n');
                metadata.append("\n[CHAPTER]\nTIMEBASE=1/1000\n")
                        .append("START=").append(startMillis).append('\n')
                        .append("END=").append(endMillis).append('\n')
                        .append("title=").append(escapeMetadata(title)).append('\n');
                tracklistLines.add(String.format(Locale.ROOT, "%s - %03d. %s",
                        formatTimestamp(startMillis / 1000), track.getIndex(), title));
                startMillis = endMillis;
            }

            Files.writeString(concatListPath, concatList, StandardCharsets.UTF_8);
            Files.writeString(metadataPath, metadata, StandardCharsets.UTF_8);
            Files.write(stagedTracklist, tracklistLines, StandardCharsets.UTF_8);

            log(logger, "Đang ghép âm thanh và ghi " + completedTracks.size() + " chương vào MP3...");
            encodeMergedAudio(concatListPath, metadataPath, hasCover ? coverPath : null, stagedAudio, audioBitrate);
            publishMerge(stagedAudio, stagedTracklist, mergedOutputPath, tracklistOutputPath);
            log(logger, "Đã tạo file tổng: " + mergedOutputPath.getFileName());
            log(logger, "Đã xuất danh sách mốc thời gian: " + tracklistOutputPath.getFileName());

            if (deleteIndividualFilesAfterMerge) {
                deleteIndividualFiles(completedTracks, logger);
            }
            return mergedOutputPath;
        } finally {
            try {
                LocalFiles.deleteTemporaryDirectory(workDirectory);
            } catch (IOException e) {
                log(logger, "Không thể dọn thư mục ghép tạm " + workDirectory + ": " + e.getMessage());
            }
        }
    }

    private ProcessExecutor.ProcessResult prepareAudio(Path source, Path segment) throws IOException, InterruptedException {
        // PCM giữ thông số giống nhau giữa các đoạn và loại APIC khỏi đầu vào của concat.
        ProcessExecutor.ProcessResult result = processExecutor.executeWithSeparateError(List.of(
                AppConfig.FFmpeg_PATH, "-nostdin", "-hide_banner", "-loglevel", "info", "-nostats",
                "-xerror", "-y", "-progress", "pipe:1",
                "-f", "mp3", "-i", source.toString(), "-map", "0:a:0", "-map_metadata", "-1", "-map_chapters", "-1",
                "-af", "asetpts=N/SR/TB", "-ar", Integer.toString(AppConfig.AUDIO_SAMPLE_RATE), "-ac", "2",
                "-c:a", "pcm_s16le", "-rf64", "auto", segment.toString()
        ));
        checkCancelled();
        if (!result.isSuccess() || !hasContent(segment)) {
            throw new IOException("Không thể chuẩn hóa bài " + source.getFileName() + ":\n" + result.errorOutput());
        }
        return result;
    }

    private long readDurationMicros(String progress, Path source) throws IOException {
        Matcher times = OUTPUT_TIME.matcher(progress);
        long durationMicros = 0;
        while (times.find()) {
            durationMicros = Long.parseLong(times.group(1));
        }
        if (durationMicros == 0) {
            throw new IOException("Không xác định được thời lượng âm thanh của bài " + source.getFileName());
        }
        return durationMicros;
    }

    private boolean extractCover(Path source, Path coverPath, String inputDescription, Consumer<String> logger)
            throws IOException, InterruptedException {
        Matcher pictures = ATTACHED_PICTURE.matcher(inputDescription);
        while (pictures.find()) {
            checkCancelled();
            ProcessExecutor.ProcessResult result = processExecutor.executeWithSeparateError(List.of(
                    AppConfig.FFmpeg_PATH, "-nostdin", "-hide_banner", "-loglevel", "error", "-xerror", "-y",
                    "-f", "mp3", "-i", source.toString(), "-map", "0:" + pictures.group(1),
                    "-frames:v", "1", "-c:v", "mjpeg", "-q:v", "2", "-update", "1", coverPath.toString()
            ));
            checkCancelled();
            if (result.isSuccess() && hasContent(coverPath)) {
                return true;
            }
            Files.deleteIfExists(coverPath);
            log(logger, "Không thể đọc ảnh bìa từ " + source.getFileName() + ".");
        }
        return false;
    }

    private void encodeMergedAudio(Path concatList, Path metadata, Path cover, Path output, String audioBitrate)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                AppConfig.FFmpeg_PATH, "-nostdin", "-hide_banner", "-loglevel", "error", "-xerror", "-y",
                "-f", "concat", "-safe", "1", "-i", concatList.toString(),
                "-f", "ffmetadata", "-i", metadata.toString()
        ));
        if (cover != null) {
            command.addAll(List.of("-i", cover.toString()));
        }
        command.addAll(List.of("-map", "0:a:0", "-map_metadata", "1", "-map_chapters", "1",
                "-c:a", "libmp3lame", "-b:a", audioBitrate, "-id3v2_version", "3"));
        if (cover != null) {
            command.addAll(List.of("-map", "2:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic",
                    "-metadata:s:v:0", "title=Album cover", "-metadata:s:v:0", "comment=Cover (front)"));
        }
        command.add(output.toString());

        checkCancelled();
        ProcessExecutor.ProcessResult result = processExecutor.executeWithSeparateError(command);
        checkCancelled();
        if (!result.isSuccess() || !hasContent(output)) {
            throw new IOException("Ghép file MP3 thất bại. Chi tiết từ FFmpeg:\n" + result.errorOutput());
        }
    }

    private boolean hasContent(Path file) throws IOException {
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) > 0;
    }

    private String singleLine(String value) {
        return value.replaceAll("\\R", " ").replace('\0', ' ');
    }

    private String escapeMetadata(String value) {
        return value.replace("\\", "\\\\").replace("=", "\\=").replace(";", "\\;").replace("#", "\\#");
    }

    private boolean isPlaylistMp3(Path directory, Path file) {
        Path absoluteFile = file.toAbsolutePath().normalize();
        return directory.equals(absoluteFile.getParent())
                && absoluteFile.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mp3")
                && Files.isRegularFile(absoluteFile, LinkOption.NOFOLLOW_LINKS);
    }

    private Path resolveMergedOutput(Path directory, PlaylistInfo playlist, List<TrackItem> tracks) {
        Set<Path> sourceFiles = tracks.stream()
                .map(track -> Path.of(track.getOutputFilePath()).toAbsolutePath().normalize())
                .collect(Collectors.toSet());
        String baseName = playlist.getSanitizedTitle() + "_FULL_PLAYLIST";
        Path destination = directory.resolve(baseName + ".mp3");
        for (int suffix = 2; sourceFiles.contains(destination); suffix++) {
            destination = directory.resolve(baseName + " (" + suffix + ").mp3");
        }
        return destination;
    }

    private void publishMerge(Path audio, Path tracklist, Path audioDestination, Path tracklistDestination)
            throws IOException, InterruptedException {
        Path previousTracklist = tracklist.resolveSibling("tracklist.previous");
        boolean hadTracklist = Files.exists(tracklistDestination, LinkOption.NOFOLLOW_LINKS);
        if (hadTracklist) {
            if (!Files.isRegularFile(tracklistDestination, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Không thể thay thế danh sách mốc thời gian: " + tracklistDestination);
            }
            Files.copy(tracklistDestination, previousTracklist);
        }
        checkCancelled();
        Files.move(tracklist, tracklistDestination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        try {
            Files.move(audio, audioDestination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            try {
                if (hadTracklist) {
                    Files.move(previousTracklist, tracklistDestination,
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.deleteIfExists(tracklistDestination);
                }
            } catch (IOException rollbackError) {
                e.addSuppressed(rollbackError);
            }
            throw e;
        }
    }

    private void deleteIndividualFiles(List<TrackItem> tracks, Consumer<String> logger) {
        int deletedCount = 0;
        for (TrackItem track : tracks) {
            if (processExecutor.isCancelled()) {
                break;
            }
            Path file = Path.of(track.getOutputFilePath());
            try {
                if (Files.deleteIfExists(file)) {
                    deletedCount++;
                }
            } catch (IOException e) {
                log(logger, "Không thể xóa file MP3 lẻ " + file.getFileName() + ": " + e.getMessage());
            }
        }
        log(logger, String.format("Đã dọn dẹp %d file MP3 lẻ theo tùy chọn.", deletedCount));
    }

    private void checkCancelled() throws InterruptedException {
        if (processExecutor.isCancelled() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Đã hủy quá trình ghép file MP3.");
        }
    }

    private String formatTimestamp(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    private void log(Consumer<String> logger, String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }
}
