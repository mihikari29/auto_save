package com.minh.autosave.service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.minh.autosave.util.LocalFiles;

public final class DownloadHistoryService {

    public static final String HISTORY_FILE_NAME = ".autosave-downloads.properties";

    public ScanResult scan(Path requestedRoot) throws IOException {
        Path root = resolveRoot(requestedRoot);
        List<Entry> entries = new ArrayList<>();
        List<Path> corruptDirectories = new ArrayList<>();
        int[] scanErrors = {0};

        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                try {
                    return directory.equals(directory.toRealPath())
                            ? FileVisitResult.CONTINUE
                            : FileVisitResult.SKIP_SUBTREE;
                } catch (IOException e) {
                    scanErrors[0]++;
                    return FileVisitResult.SKIP_SUBTREE;
                }
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (!file.getFileName().toString().equals(HISTORY_FILE_NAME)
                        || !attributes.isRegularFile()
                        || Files.isSymbolicLink(file)) {
                    return FileVisitResult.CONTINUE;
                }

                Path directory = file.getParent();
                try {
                    DownloadHistoryStore store = new DownloadHistoryStore(directory);
                    if (store.recoveredFromCorruptFile()) {
                        corruptDirectories.add(directory);
                    } else {
                        for (DownloadHistoryStore.RawEntry entry : store.listEntries()) {
                            entries.add(new Entry(directory, entry.key(), entry.fileName(), entry.output(),
                                    entry.available(), entry.sizeBytes()));
                        }
                    }
                } catch (IOException e) {
                    scanErrors[0]++;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException failure) {
                scanErrors[0]++;
                return FileVisitResult.CONTINUE;
            }
        });

        entries.sort(Comparator.comparing(Entry::historyDirectory)
                .thenComparing(Entry::fileName, String.CASE_INSENSITIVE_ORDER));
        corruptDirectories.sort(Comparator.naturalOrder());
        return new ScanResult(root, entries, corruptDirectories, scanErrors[0]);
    }

    public boolean removeEntry(Path requestedRoot, Entry entry) throws IOException {
        Path root = resolveRoot(requestedRoot);
        Path directory = resolveContainedDirectory(root, entry.historyDirectory());
        DownloadHistoryStore store = new DownloadHistoryStore(directory);
        return store.remove(entry.recordKey());
    }

    public int removeMissingEntries(Path requestedRoot) throws IOException {
        ScanResult result = scan(requestedRoot);
        int removed = 0;
        for (Entry entry : result.entries()) {
            if (!entry.available() && removeEntry(result.root(), entry)) {
                removed++;
            }
        }
        return removed;
    }

    public int removeCorruptHistoryFiles(Path requestedRoot, ScanResult scanResult) throws IOException {
        Path root = resolveRoot(requestedRoot);
        int removed = 0;
        for (Path recordedDirectory : scanResult.corruptDirectories()) {
            Path directory = resolveContainedDirectory(root, recordedDirectory);
            Path historyFile = directory.resolve(HISTORY_FILE_NAME);
            if (Files.isRegularFile(historyFile, LinkOption.NOFOLLOW_LINKS) && Files.deleteIfExists(historyFile)) {
                removed++;
            }
        }
        return removed;
    }

    private Path resolveRoot(Path requestedRoot) throws IOException {
        if (requestedRoot == null) {
            throw new IOException("Chưa chọn thư mục gốc để quản lý lịch sử.");
        }
        return LocalFiles.createSaveDirectory(requestedRoot.toString()).toRealPath();
    }

    private Path resolveContainedDirectory(Path root, Path requestedDirectory) throws IOException {
        Path directory = requestedDirectory.toAbsolutePath().normalize().toRealPath();
        if (!directory.startsWith(root) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Thư mục lịch sử nằm ngoài thư mục đang quản lý: " + requestedDirectory);
        }
        return directory;
    }

    public record Entry(
            Path historyDirectory,
            String recordKey,
            String fileName,
            Path outputFile,
            boolean available,
            long sizeBytes
    ) {
        public Entry {
            fileName = fileName == null || fileName.isBlank() ? "(tên tệp không hợp lệ)" : fileName;
        }
    }

    public record ScanResult(
            Path root,
            List<Entry> entries,
            List<Path> corruptDirectories,
            int scanErrors
    ) {
        public ScanResult {
            entries = List.copyOf(entries);
            corruptDirectories = List.copyOf(corruptDirectories);
        }

        public long availableCount() {
            return entries.stream().filter(Entry::available).count();
        }

        public long missingCount() {
            return entries.size() - availableCount();
        }
    }
}
