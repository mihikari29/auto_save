package com.minh.autosave.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

import com.minh.autosave.model.DownloadFormat;
import com.minh.autosave.util.LocalFiles;

public final class UserPreferencesStore {

    private final Path preferencesFile;
    private String lastWarning = "";

    public UserPreferencesStore() {
        Path file;
        try {
            file = LocalFiles.createLocalApplicationDirectory().resolve("preferences.properties");
        } catch (IOException | RuntimeException e) {
            file = null;
            lastWarning = "Không thể mở thư mục tùy chọn cục bộ: " + e.getMessage();
        }
        preferencesFile = file;
    }

    public UserPreferencesStore(Path preferencesFile) {
        Path validatedFile = null;
        if (preferencesFile != null) {
            try {
                Path candidate = preferencesFile.toAbsolutePath().normalize();
                Path parent = candidate.getParent();
                if (parent == null || candidate.getFileName() == null) {
                    throw new IOException("Đường dẫn tệp tùy chọn không hợp lệ: " + preferencesFile);
                }
                validatedFile = LocalFiles.createSaveDirectory(parent.toString())
                        .resolve(candidate.getFileName()).normalize();
            } catch (IOException | RuntimeException e) {
                lastWarning = "Từ chối đường dẫn tùy chọn không cục bộ: " + e.getMessage();
            }
        }
        this.preferencesFile = validatedFile;
    }

    public Preferences load() {
        if (preferencesFile == null) {
            return Preferences.defaults();
        }

        Properties properties = new Properties();
        try {
            if (Files.exists(preferencesFile, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(preferencesFile, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Tệp tùy chọn không hợp lệ: " + preferencesFile);
                }
                try (Reader reader = Files.newBufferedReader(preferencesFile, StandardCharsets.UTF_8)) {
                    properties.load(reader);
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            lastWarning = "Không thể đọc tùy chọn cục bộ; dùng giá trị mặc định: " + e.getMessage();
            return Preferences.defaults();
        }

        DownloadFormat format = parseFormat(properties.getProperty("format"));
        String bitrate = parseBitrate(properties.getProperty("audio.bitrate"));
        return new Preferences(
                format,
                bitrate,
                parseBoolean(properties.getProperty("audio.embedThumbnail"), false),
                parseBoolean(properties.getProperty("download.skipExisting"), true),
                parseBoolean(properties.getProperty("playlist.mergeMp3"), true),
                parseBoolean(properties.getProperty("playlist.deleteSinglesAfterMerge"), false)
        );
    }

    public void save(Preferences preferences) throws IOException {
        if (preferencesFile == null) {
            throw new IOException(lastWarning.isBlank()
                    ? "Không xác định được thư mục lưu tùy chọn cục bộ."
                    : lastWarning);
        }
        Path parent = preferencesFile.getParent();
        if (parent == null) {
            throw new IOException("Đường dẫn tệp tùy chọn không có thư mục cha: " + preferencesFile);
        }
        LocalFiles.createSaveDirectory(parent.toString());

        Properties properties = new Properties();
        properties.setProperty("format", preferences.format().name());
        properties.setProperty("audio.bitrate", preferences.audioBitrate());
        properties.setProperty("audio.embedThumbnail", Boolean.toString(preferences.embedThumbnail()));
        properties.setProperty("download.skipExisting", Boolean.toString(preferences.skipExisting()));
        properties.setProperty("playlist.mergeMp3", Boolean.toString(preferences.mergeMp3()));
        properties.setProperty("playlist.deleteSinglesAfterMerge", Boolean.toString(preferences.deleteSinglesAfterMerge()));

        Path temporary = Files.createTempFile(parent, ".autosave-preferences-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                properties.store(writer, "YouTube Auto Save local user preferences");
            }
            try {
                Files.move(temporary, preferencesFile, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, preferencesFile, StandardCopyOption.REPLACE_EXISTING);
            }
            lastWarning = "";
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public String getLastWarning() {
        return lastWarning;
    }

    public Path getPreferencesFile() {
        return preferencesFile;
    }

    private static DownloadFormat parseFormat(String value) {
        if (value != null) {
            try {
                return DownloadFormat.valueOf(value.strip().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // Giá trị không hợp lệ dùng định dạng mặc định.
            }
        }
        return DownloadFormat.MP3;
    }

    private static String parseBitrate(String value) {
        if (value != null) {
            for (String bitrate : new String[]{"128K", "192K", "320K"}) {
                if (bitrate.equalsIgnoreCase(value.strip())) {
                    return bitrate;
                }
            }
        }
        return AppConfig.AUDIO_BITRATE;
    }

    private static boolean parseBoolean(String value, boolean fallback) {
        if (value == null) {
            return fallback;
        }
        if (value.equalsIgnoreCase("true")) {
            return true;
        }
        if (value.equalsIgnoreCase("false")) {
            return false;
        }
        return fallback;
    }

    public record Preferences(
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            boolean skipExisting,
            boolean mergeMp3,
            boolean deleteSinglesAfterMerge
    ) {
        public Preferences {
            format = format == null ? DownloadFormat.MP3 : format;
            audioBitrate = parseBitrate(audioBitrate);
        }

        public static Preferences defaults() {
            return new Preferences(DownloadFormat.MP3, AppConfig.AUDIO_BITRATE, false, true, true, false);
        }
    }
}
