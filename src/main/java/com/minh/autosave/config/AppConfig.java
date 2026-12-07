package com.minh.autosave.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

import com.minh.autosave.util.LocalFiles;

public class AppConfig {

    private static final Properties PROPERTIES = new Properties();

    public static final String DEFAULT_SAVE_DIR;
    public static final String YT_DLP_PATH;
    public static final String FFmpeg_PATH;
    public static final int MAX_CONCURRENT_DOWNLOADS;
    public static final String AUDIO_BITRATE;
    public static final int AUDIO_SAMPLE_RATE;

    static {
        try (InputStream input = AppConfig.class.getClassLoader().getResourceAsStream("application.properties")) {
            if (input != null) {
                PROPERTIES.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            }
        } catch (IOException | IllegalArgumentException e) {
            PROPERTIES.clear();
            System.err.println("Không thể đọc application.properties, sử dụng cấu hình mặc định: " + e.getMessage());
        }

        DEFAULT_SAVE_DIR = resolveDefaultSaveDirectory();
        YT_DLP_PATH = resolveToolPath(getPropertyOrDefault("app.tools.ytdlp", "tools\\yt-dlp.exe"));
        FFmpeg_PATH = resolveToolPath(getPropertyOrDefault("app.tools.ffmpeg", "tools\\ffmpeg.exe"));
        MAX_CONCURRENT_DOWNLOADS = readIntProperty("app.download.threads", 3, 2, 4);
        AUDIO_BITRATE = readAudioBitrate(getPropertyOrDefault("app.audio.bitrate", "320K"));
        AUDIO_SAMPLE_RATE = readIntProperty("app.audio.samplerate", 44100, 1, Integer.MAX_VALUE);
    }

    private AppConfig() {
    }

    private static String getPropertyOrDefault(String key, String fallback) {
        String value = PROPERTIES.getProperty(key, "").strip();
        return value.isEmpty() ? fallback : value;
    }

    private static String resolveDefaultSaveDirectory() {
        String configured = PROPERTIES.getProperty("app.default.save.dir", "").strip();
        if (!configured.isEmpty()) {
            try {
                return LocalFiles.resolveSaveDirectory(configured).toString();
            } catch (IOException | InvalidPathException e) {
                System.err.println("Không thể dùng app.default.save.dir: " + e.getMessage());
            }
        }

        try {
            String defaultDirectory = Paths.get(System.getProperty("user.home"), "YouTube", "Auto_save")
                    .toAbsolutePath().normalize().toString();
            return LocalFiles.resolveSaveDirectory(defaultDirectory).toString();
        } catch (IOException | InvalidPathException e) {
            System.err.println("Không thể dùng thư mục lưu mặc định: " + e.getMessage());
            return "";
        }
    }

    private static int readIntProperty(String key, int fallback, int minimum, int maximum) {
        String value = getPropertyOrDefault(key, Integer.toString(fallback));
        try {
            int number = Integer.parseInt(value);
            if (number >= minimum && number <= maximum) {
                return number;
            }
        } catch (NumberFormatException ignored) {
            // Giá trị ngoài phạm vi và giá trị sai định dạng cùng dùng giá trị mặc định.
        }
        System.err.printf("Cấu hình %s=%s không hợp lệ. Sử dụng %d.%n", key, value, fallback);
        return fallback;
    }

    private static String readAudioBitrate(String value) {
        for (String bitrate : new String[]{"128K", "192K", "320K"}) {
            if (bitrate.equalsIgnoreCase(value)) {
                return bitrate;
            }
        }
        System.err.printf("Cấu hình app.audio.bitrate=%s không hợp lệ. Sử dụng 320K.%n", value);
        return "320K";
    }

    private static String resolveToolPath(String relativeOrAbsolutePath) {
        Path path = Paths.get(relativeOrAbsolutePath);
        if (!path.isAbsolute()) {
            path = Paths.get(System.getProperty("user.dir")).resolve(path).normalize();
        }
        return path.toString();
    }

    public static String getMissingToolsMessage() {
        StringBuilder sb = new StringBuilder();
        describeInvalidTool(sb, Paths.get(YT_DLP_PATH));
        describeInvalidTool(sb, Paths.get(FFmpeg_PATH));
        return sb.toString();
    }

    private static void describeInvalidTool(StringBuilder message, Path path) {
        try {
            if (!Files.isRegularFile(path)) {
                message.append("- Thiếu file: ").append(path).append('\n');
            } else if (Files.size(path) == 0) {
                message.append("- File rỗng (0 byte): ").append(path).append('\n');
            }
        } catch (IOException e) {
            message.append("- Không thể đọc file: ").append(path).append('\n');
        }
    }
}
