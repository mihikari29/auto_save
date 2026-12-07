package com.minh.autosave.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PlaylistInfo {

    private final String title;
    private final String sanitizedTitle;
    private final boolean playlist;
    private final String playlistId;
    private final List<TrackItem> tracks;

    public PlaylistInfo(String title, String sanitizedTitle, boolean playlist) {
        this(title, sanitizedTitle, playlist, "");
    }

    public PlaylistInfo(String title, String sanitizedTitle, boolean playlist, String playlistId) {
        this.title = title;
        this.sanitizedTitle = sanitizedTitle;
        this.playlist = playlist;
        this.playlistId = playlistId == null ? "" : playlistId;
        this.tracks = new ArrayList<>();
    }

    public String getTitle() {
        return title;
    }

    public String getSanitizedTitle() {
        return sanitizedTitle;
    }

    public boolean isPlaylist() {
        return playlist;
    }

    public String getPlaylistId() {
        return playlistId;
    }

    public void addTrack(TrackItem track) {
        if (track != null) {
            this.tracks.add(track);
        }
    }

    public List<TrackItem> getTracks() {
        return Collections.unmodifiableList(tracks);
    }

    public int getTotalTracks() {
        return tracks.size();
    }

    public long getCompletedCount() {
        return tracks.stream()
                .filter(t -> t.getStatus() == DownloadStatus.COMPLETED)
                .count();
    }

    public long getFailedCount() {
        return tracks.stream()
                .filter(t -> t.getStatus() == DownloadStatus.FAILED
                        || t.getStatus() == DownloadStatus.SKIPPED
                        || t.getStatus() == DownloadStatus.DUPLICATE)
                .count();
    }
}
