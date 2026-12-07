package com.minh.autosave.util;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UrlParser {

    public enum UrlType {
        SINGLE_VIDEO,
        PLAYLIST_ONLY,
        HYBRID_VIDEO_IN_PLAYLIST,
        INVALID
    }

    public record ParsedUrl(UrlType type, String videoId, String playlistId, String originalUrl) {
        public String buildSingleVideoUrl() {
            if (videoId == null || videoId.isBlank()) {
                return originalUrl;
            }
            return "https://www.youtube.com/watch?v=" + videoId;
        }

        public String buildPlaylistUrl() {
            if (playlistId == null || playlistId.isBlank()) {
                return originalUrl;
            }
            return "https://www.youtube.com/playlist?list=" + playlistId;
        }
    }

    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern PLAYLIST_ID = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern SHORT_LINK_PATH = Pattern.compile("/(" + VIDEO_ID.pattern() + ")/?");
    private static final Pattern VIDEO_PATH = Pattern.compile("/(?:shorts|embed|live)/(" + VIDEO_ID.pattern() + ")/?");

    private UrlParser() {
    }

    public static ParsedUrl parse(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return new ParsedUrl(UrlType.INVALID, null, null, rawUrl);
        }

        String trimmedUrl = rawUrl.strip();
        if (!trimmedUrl.regionMatches(true, 0, "https://", 0, 8)
                && !trimmedUrl.regionMatches(true, 0, "http://", 0, 7)) {
            trimmedUrl = "https://" + trimmedUrl;
        }

        URI url;
        try {
            url = URI.create(trimmedUrl);
        } catch (IllegalArgumentException e) {
            return new ParsedUrl(UrlType.INVALID, null, null, trimmedUrl);
        }
        if (!("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))
                || url.getHost() == null || url.getRawUserInfo() != null || url.getPort() != -1) {
            return new ParsedUrl(UrlType.INVALID, null, null, trimmedUrl);
        }

        String host = url.getHost().toLowerCase(Locale.ROOT).replaceFirst("^(www|m|music)\\.", "");
        String path = url.getRawPath();
        String videoId;
        if (host.equals("youtu.be")) {
            videoId = extractGroup(SHORT_LINK_PATH, path);
        } else if (host.equals("youtube.com")) {
            videoId = "/watch".equals(path) ? queryId(url, "v", VIDEO_ID) : extractGroup(VIDEO_PATH, path);
        } else {
            return new ParsedUrl(UrlType.INVALID, null, null, trimmedUrl);
        }

        String playlistId = queryId(url, "list", PLAYLIST_ID);
        if (videoId != null && playlistId != null) {
            return new ParsedUrl(UrlType.HYBRID_VIDEO_IN_PLAYLIST, videoId, playlistId, trimmedUrl);
        }
        if (playlistId != null) {
            return new ParsedUrl(UrlType.PLAYLIST_ONLY, null, playlistId, trimmedUrl);
        }
        if (videoId != null) {
            return new ParsedUrl(UrlType.SINGLE_VIDEO, videoId, null, trimmedUrl);
        }
        return new ParsedUrl(UrlType.INVALID, null, null, trimmedUrl);
    }

    private static String extractGroup(Pattern pattern, String input) {
        Matcher matcher = pattern.matcher(input);
        return matcher.matches() ? matcher.group(1) : null;
    }

    private static String queryId(URI url, String key, Pattern pattern) {
        String query = url.getRawQuery();
        if (query == null) {
            return null;
        }

        String prefix = key + "=";
        for (String parameter : query.split("&")) {
            if (parameter.startsWith(prefix)) {
                String value = URLDecoder.decode(parameter.substring(prefix.length()), StandardCharsets.UTF_8);
                return pattern.matcher(value).matches() ? value : null;
            }
        }
        return null;
    }
}
