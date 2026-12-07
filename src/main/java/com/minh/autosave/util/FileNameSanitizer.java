package com.minh.autosave.util;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class FileNameSanitizer {

    // Các ký tự cấm đặt tên file/thư mục trên Windows: \ / : * ? " < > | và ký tự điều khiển
    private static final Pattern ILLEGAL_WINDOWS_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");
    private static final Pattern MULTIPLE_SPACES = Pattern.compile("\\s+");
    private static final int MAX_NAME_LENGTH = 120;

    private static final Set<String> RESERVED_WINDOWS_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
            "COM¹", "COM²", "COM³", "LPT¹", "LPT²", "LPT³"
    );

    private FileNameSanitizer() {
    }

    public static String sanitize(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "Untitled";
        }

        String cleaned = ILLEGAL_WINDOWS_CHARS.matcher(rawName).replaceAll("_");
        cleaned = MULTIPLE_SPACES.matcher(cleaned).replaceAll(" ").trim();

        int firstDot = cleaned.indexOf('.');
        String stem = firstDot < 0 ? cleaned : cleaned.substring(0, firstDot).stripTrailing();
        if (RESERVED_WINDOWS_NAMES.contains(stem.toUpperCase(Locale.ROOT))) {
            cleaned = "_" + cleaned;
        }

        if (cleaned.length() > MAX_NAME_LENGTH) {
            int end = MAX_NAME_LENGTH;
            if (Character.isHighSurrogate(cleaned.charAt(end - 1))) {
                end--;
            }
            cleaned = cleaned.substring(0, end);
        }

        // Windows không cho phép tên file/thư mục kết thúc bằng dấu chấm hoặc dấu cách
        while (cleaned.endsWith(".") || cleaned.endsWith(" ")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }

        if (cleaned.isEmpty()) {
            cleaned = "Untitled";
        }

        return cleaned;
    }

    public static String formatIndexedFileName(int index, int totalTracks, String rawTitle, String extension) {
        int digits = Math.max(3, String.valueOf(totalTracks).length());
        String prefix = String.format(Locale.ROOT, "%0" + digits + "d", index);
        String safeTitle = sanitize(rawTitle);
        String cleanExt = extension.startsWith(".") ? extension.substring(1) : extension;
        return prefix + " - " + safeTitle + "." + cleanExt;
    }
}
