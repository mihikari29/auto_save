package com.minh.autosave.service;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.minh.autosave.config.AppConfig;
import com.minh.autosave.model.DownloadStatus;
import com.minh.autosave.model.PlaylistInfo;
import com.minh.autosave.model.TrackItem;
import com.minh.autosave.util.FileNameSanitizer;
import com.minh.autosave.util.ProcessExecutor;

public class YoutubeMetadataService {

    private static final Set<String> UNAVAILABLE_TITLES = Set.of(
            "[Deleted video]",
            "[Private video]",
            "Deleted video",
            "Private video"
    );

    private final ProcessExecutor processExecutor;

    public YoutubeMetadataService(ProcessExecutor processExecutor) {
        this.processExecutor = processExecutor;
    }

    public PlaylistInfo fetchMetadata(String targetUrl, Consumer<String> logger) throws IOException, InterruptedException {
        log(logger, "Đang phân tích dữ liệu từ YouTube...");

        List<String> command = List.of(
                AppConfig.YT_DLP_PATH, "--ignore-config", "--flat-playlist", "-J",
                "--no-warnings", "--ignore-errors", "--encoding", "utf-8", "--", targetUrl
        );
        ProcessExecutor.ProcessResult result = processExecutor.executeWithSeparateError(command);

        if (result.cancelled() || processExecutor.isCancelled()) {
            throw new InterruptedException("Người dùng đã hủy quá trình quét dữ liệu.");
        }

        String diagnostic = result.errorOutput().isBlank()
                ? "Mã thoát " + result.exitCode()
                : result.errorOutput().strip();
        if (!result.isSuccess()) {
            throw new IOException("Không thể lấy dữ liệu từ yt-dlp.\n" + diagnostic);
        }

        JsonElement metadata;
        try {
            metadata = JsonParser.parseString(result.output());
        } catch (JsonParseException e) {
            throw new IOException("yt-dlp trả về JSON không hợp lệ.\n" + diagnostic, e);
        }
        if (!metadata.isJsonObject()) {
            throw new IOException("Không nhận được dữ liệu video từ yt-dlp.\n" + diagnostic);
        }

        JsonObject root = metadata.getAsJsonObject();
        String type = getStringOrDefault(root, "_type", "video");
        if ("playlist".equalsIgnoreCase(type)) {
            JsonElement entries = root.get("entries");
            if (entries == null || !entries.isJsonArray()) {
                throw new IOException("Dữ liệu của yt-dlp thiếu danh sách video.\n" + diagnostic);
            }
            return parsePlaylistJson(root, entries.getAsJsonArray(), logger);
        }
        return parseSingleVideoJson(root, targetUrl, logger);
    }

    private PlaylistInfo parsePlaylistJson(JsonObject root, JsonArray entries, Consumer<String> logger) {
        String rawPlaylistTitle = getStringOrDefault(root, "title", "YouTube_Playlist");
        String safePlaylistTitle = FileNameSanitizer.sanitize(rawPlaylistTitle);

        String playlistId = getStringOrDefault(root, "id", "");
        PlaylistInfo playlistInfo = new PlaylistInfo(rawPlaylistTitle, safePlaylistTitle, true, playlistId);
        for (int row = 0; row < entries.size(); row++) {
            int index = row + 1;
            JsonElement element = entries.get(row);
            JsonObject entry = element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
            String videoId = getStringOrDefault(entry, "id", "");
            String rawTitle = getStringOrDefault(entry, "title", "Track_" + index);
            long duration = getLongOrDefault(entry, "duration", 0L);

            String videoUrl = getStringOrDefault(entry, "url", "");
            if (!videoUrl.startsWith("https://") && !videoUrl.startsWith("http://") && !videoId.isBlank()) {
                videoUrl = "https://www.youtube.com/watch?v=" + videoId;
            }

            String safeTitle = FileNameSanitizer.sanitize(rawTitle);
            TrackItem item = new TrackItem(index, videoId, rawTitle, safeTitle, videoUrl, duration);

            if (videoId.isBlank() || UNAVAILABLE_TITLES.contains(rawTitle.trim())) {
                item.setErrorMessage("Video đã bị chủ kênh ẩn hoặc xóa khỏi YouTube.");
                item.setStatus(DownloadStatus.SKIPPED);
            }

            playlistInfo.addTrack(item);
        }

        log(logger, String.format("Tìm thấy danh sách phát \"%s\" gồm %d mục.", rawPlaylistTitle, playlistInfo.getTotalTracks()));
        return playlistInfo;
    }

    private PlaylistInfo parseSingleVideoJson(JsonObject root, String fallbackUrl, Consumer<String> logger) {
        String videoId = getStringOrDefault(root, "id", "");
        String rawTitle = getStringOrDefault(root, "title", "YouTube_Audio");
        String safeTitle = FileNameSanitizer.sanitize(rawTitle);
        long duration = getLongOrDefault(root, "duration", 0L);
        String webpageUrl = getStringOrDefault(root, "webpage_url", fallbackUrl);

        PlaylistInfo info = new PlaylistInfo(rawTitle, safeTitle, false);
        TrackItem singleTrack = new TrackItem(1, videoId, rawTitle, safeTitle, webpageUrl, duration);
        info.addTrack(singleTrack);

        log(logger, "Đã nhận diện video đơn: \"" + rawTitle + "\"");
        return info;
    }

    private String getStringOrDefault(JsonObject obj, String key, String defaultValue) {
        JsonElement value = obj.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : defaultValue;
    }

    private long getLongOrDefault(JsonObject obj, String key, long defaultValue) {
        JsonElement value = obj.get(key);
        if (value != null && value.isJsonPrimitive()) {
            try {
                double duration = value.getAsDouble();
                return Double.isFinite(duration) && duration >= 0 ? Math.round(duration) : defaultValue;
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private void log(Consumer<String> logger, String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }
}
