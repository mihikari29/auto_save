package com.minh.autosave.util;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Locale;

public final class LocalFiles {

    private static final String LOCAL_SETTINGS_DIRECTORY = "YouTubeAutoSave";

    private LocalFiles() {
    }

    public static Path createSaveDirectory(String requestedDirectory) throws IOException {
        return Files.createDirectories(resolveSaveDirectory(requestedDirectory));
    }

    public static Path resolveSaveDirectory(String requestedDirectory) throws IOException {
        if (requestedDirectory == null || requestedDirectory.isBlank()) {
            throw new IOException("Vui lòng chọn thư mục lưu trên ổ đĩa cục bộ.");
        }
        Path requested = Path.of(requestedDirectory).toAbsolutePath().normalize();
        requireLocalPath(requested);

        // Kiểm tra đích thật của thư mục cha hiện có trước khi tạo thư mục mới.
        Path existing = requested;
        while (existing.getParent() != null && Files.notExists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        Path realDirectory = existing.toRealPath();
        if (!Files.isDirectory(realDirectory)) {
            throw new IOException("Đường dẫn lưu phải là thư mục: " + realDirectory);
        }
        Path resolved = realDirectory.resolve(existing.relativize(requested));
        requireLocalPath(resolved);
        return resolved;
    }

    public static Path createLocalApplicationDirectory() throws IOException {
        String localAppData = System.getenv("LOCALAPPDATA");
        IOException environmentFailure = null;
        if (localAppData != null && !localAppData.isBlank()) {
            try {
                return createSaveDirectory(Path.of(localAppData).resolve(LOCAL_SETTINGS_DIRECTORY).toString());
            } catch (IOException e) {
                environmentFailure = e;
            }
        }

        Path fallback = Path.of(System.getProperty("user.home"), "AppData", "Local");
        try {
            return createSaveDirectory(fallback.resolve(LOCAL_SETTINGS_DIRECTORY).toString());
        } catch (IOException e) {
            if (environmentFailure != null) {
                e.addSuppressed(environmentFailure);
            }
            throw e;
        }
    }

    private static void requireLocalPath(Path path) throws IOException {
        if (path.getRoot().toString().startsWith("\\\\")) {
            throw new IOException("Vui lòng chọn thư mục trên ổ đĩa cục bộ: " + path);
        }

        for (String variable : List.of("OneDrive", "OneDriveConsumer", "OneDriveCommercial")) {
            String syncedDirectory = System.getenv(variable);
            if (syncedDirectory != null && !syncedDirectory.isBlank()
                    && path.startsWith(Path.of(syncedDirectory).toAbsolutePath().normalize())) {
                throw new IOException("Vui lòng chọn thư mục ngoài OneDrive: " + path);
            }
        }
        for (Path component : path) {
            String name = component.toString().toLowerCase(Locale.ROOT);
            if (name.equals("onedrive") || name.startsWith("onedrive - ")) {
                throw new IOException("Vui lòng chọn thư mục ngoài OneDrive: " + path);
            }
        }
    }

    public static void deleteTemporaryDirectory(Path directory) throws IOException {
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                if (failure != null) {
                    throw failure;
                }
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
