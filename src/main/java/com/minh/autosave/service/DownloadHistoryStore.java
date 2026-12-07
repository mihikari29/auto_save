package com.minh.autosave.service;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import com.minh.autosave.model.DownloadFormat;
import com.minh.autosave.model.TrackItem;

final class DownloadHistoryStore {

    private final Path historyPath;
    private final Properties history = new Properties();
    private boolean recoveredFromCorruptFile;

    DownloadHistoryStore(Path directory) throws IOException {
        historyPath = directory.resolve(".autosave-downloads.properties");
        if (Files.isRegularFile(historyPath, LinkOption.NOFOLLOW_LINKS)) {
            try (Reader reader = Files.newBufferedReader(historyPath, StandardCharsets.UTF_8)) {
                history.load(reader);
            } catch (IllegalArgumentException e) {
                history.clear();
                recoveredFromCorruptFile = true;
            }
        } else if (Files.exists(historyPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Tệp lịch sử tải xuống không hợp lệ: " + historyPath);
        }
    }

    boolean recoveredFromCorruptFile() {
        return recoveredFromCorruptFile;
    }

    synchronized Path find(
            TrackItem track, DownloadFormat format, String audioBitrate, boolean embedThumbnail
    ) {
        String fileName = history.getProperty(key(track, format, audioBitrate, embedThumbnail));
        if (fileName == null) {
            return null;
        }

        Path file;
        try {
            file = Path.of(fileName);
        } catch (RuntimeException e) {
            return null;
        }
        if (file.isAbsolute() || file.getNameCount() != 1) {
            return null;
        }
        Path output = historyPath.getParent().resolve(file).normalize();
        try {
            return output.getParent().equals(historyPath.getParent())
                    && Files.isRegularFile(output, LinkOption.NOFOLLOW_LINKS)
                    && Files.size(output) > 0 ? output : null;
        } catch (IOException e) {
            return null;
        }
    }

    synchronized void record(
            TrackItem track, DownloadFormat format, String audioBitrate, boolean embedThumbnail, Path output
    ) throws IOException {
        history.setProperty(key(track, format, audioBitrate, embedThumbnail), output.getFileName().toString());
        persist();
    }

    synchronized List<RawEntry> listEntries() {
        List<RawEntry> entries = new ArrayList<>();
        history.stringPropertyNames().stream().sorted().forEach(recordKey -> {
            String fileName = history.getProperty(recordKey, "");
            Path output = resolveFile(fileName);
            boolean available = false;
            long size = 0;
            if (output != null) {
                try {
                    available = Files.isRegularFile(output, LinkOption.NOFOLLOW_LINKS) && Files.size(output) > 0;
                    if (available) {
                        size = Files.size(output);
                    }
                } catch (IOException ignored) {
                    available = false;
                }
            }
            entries.add(new RawEntry(recordKey, fileName, output, available, size));
        });
        return List.copyOf(entries);
    }

    synchronized boolean remove(String recordKey) throws IOException {
        if (history.remove(recordKey) == null) {
            return false;
        }
        persist();
        return true;
    }

    Path getDirectory() {
        return historyPath.getParent();
    }

    private Path resolveFile(String fileName) {
        try {
            Path file = Path.of(fileName);
            if (fileName.isBlank() || file.isAbsolute() || file.getNameCount() != 1) {
                return null;
            }
            Path output = historyPath.getParent().resolve(file).normalize();
            return output.getParent().equals(historyPath.getParent()) ? output : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void persist() throws IOException {
        Path temporaryHistory = Files.createTempFile(historyPath.getParent(), ".autosave-downloads-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporaryHistory, StandardCharsets.UTF_8)) {
                history.store(writer, "Completed YouTube Auto Save downloads");
            }
            try {
                Files.move(temporaryHistory, historyPath, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporaryHistory, historyPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporaryHistory);
        }
    }

    private String key(TrackItem track, DownloadFormat format, String bitrate, boolean embedThumbnail) {
        String identity = track.getVideoId().isBlank() ? track.getUrl() : track.getVideoId();
        String preferences = format.getExtension() + "\n"
                + (format == DownloadFormat.MP3 ? bitrate : "") + "\n"
                + (format == DownloadFormat.MP3 && embedThumbnail);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (identity + "\n" + preferences).getBytes(StandardCharsets.UTF_8));
            return "download." + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Java runtime does not support SHA-256.", e);
        }
    }

    record RawEntry(String key, String fileName, Path output, boolean available, long sizeBytes) {
    }
}
