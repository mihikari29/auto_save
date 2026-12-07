package com.minh.autosave.model;

public class TrackItem {

    private final int index;
    private final String videoId;
    private final String originalTitle;
    private final String sanitizedTitle;
    private final String url;
    private final long durationSeconds;

    private volatile double progress;
    private volatile DownloadStatus status;
    private volatile String outputFilePath;
    private volatile String errorMessage;

    public TrackItem(int index, String videoId, String originalTitle, String sanitizedTitle, String url, long durationSeconds) {
        this.index = index;
        this.videoId = videoId;
        this.originalTitle = originalTitle;
        this.sanitizedTitle = sanitizedTitle;
        this.url = url;
        this.durationSeconds = durationSeconds;
        this.progress = 0.0;
        this.status = DownloadStatus.WAITING;
    }

    public int getIndex() {
        return index;
    }

    public String getVideoId() {
        return videoId;
    }

    public String getOriginalTitle() {
        return originalTitle;
    }

    public String getSanitizedTitle() {
        return sanitizedTitle;
    }

    public String getUrl() {
        return url;
    }

    public long getDurationSeconds() {
        return durationSeconds;
    }

    public double getProgress() {
        return progress;
    }

    public void setProgress(double progress) {
        this.progress = Double.isFinite(progress) ? Math.max(0.0, Math.min(100.0, progress)) : 0.0;
    }

    public DownloadStatus getStatus() {
        return status;
    }

    public void setStatus(DownloadStatus status) {
        this.status = status;
    }

    public String getOutputFilePath() {
        return outputFilePath;
    }

    public void setOutputFilePath(String outputFilePath) {
        this.outputFilePath = outputFilePath;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getFormattedDuration() {
        if (durationSeconds <= 0) {
            return "--:--";
        }
        long hours = durationSeconds / 3600;
        long minutes = (durationSeconds % 3600) / 60;
        long seconds = durationSeconds % 60;
        if (hours > 0) {
            return String.format("%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%02d:%02d", minutes, seconds);
    }
}
