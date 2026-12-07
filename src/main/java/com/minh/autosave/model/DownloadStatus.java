package com.minh.autosave.model;

public enum DownloadStatus {
    WAITING("Đang chờ"),
    DOWNLOADING("Đang tải..."),
    CONVERTING("Đang chuyển đổi..."),
    COMPLETED("Hoàn tất"),
    FAILED("Lỗi"),
    SKIPPED("Bỏ qua (Ẩn/Xóa)"),
    DUPLICATE("Trùng video — bỏ qua"),
    CANCELLED("Đã hủy");

    private final String displayText;

    DownloadStatus(String displayText) {
        this.displayText = displayText;
    }

    public String getDisplayText() {
        return displayText;
    }

    @Override
    public String toString() {
        return displayText;
    }
}
