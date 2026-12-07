package com.minh.autosave.model;

public enum DownloadFormat {
    MP3("mp3", "MP3 (Chỉ âm thanh)"),
    MP4("mp4", "MP4 (Video + Âm thanh)");

    private final String extension;
    private final String displayLabel;

    DownloadFormat(String extension, String displayLabel) {
        this.extension = extension;
        this.displayLabel = displayLabel;
    }

    public String getExtension() {
        return extension;
    }

    public String getDisplayLabel() {
        return displayLabel;
    }

    @Override
    public String toString() {
        return displayLabel;
    }
}
