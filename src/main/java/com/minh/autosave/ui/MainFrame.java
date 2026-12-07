package com.minh.autosave.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.reflect.InvocationTargetException;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

import com.formdev.flatlaf.FlatClientProperties;
import com.minh.autosave.config.AppConfig;
import com.minh.autosave.config.UserPreferencesStore;
import com.minh.autosave.model.DownloadFormat;
import com.minh.autosave.model.DownloadStatus;
import com.minh.autosave.model.PlaylistInfo;
import com.minh.autosave.model.TrackItem;
import com.minh.autosave.service.AudioMergeService;
import com.minh.autosave.service.DownloadService;
import com.minh.autosave.service.DownloadService.DownloadPlan;
import com.minh.autosave.service.YoutubeMetadataService;
import com.minh.autosave.util.LocalFiles;
import com.minh.autosave.util.ProcessExecutor;
import com.minh.autosave.util.UrlParser;

public class MainFrame extends JFrame {

    private JTextField urlField;
    private JButton pasteUrlButton;

    private JTextField saveDirField;
    private JButton browseDirButton;
    private JButton openDirButton;

    private JRadioButton mp3Radio;
    private JRadioButton mp4Radio;
    private JComboBox<String> audioBitrateBox;
    private JCheckBox embedThumbnailCheckBox;
    private JCheckBox mergeMp3CheckBox;
    private JCheckBox deleteSinglesAfterMergeCheckBox;
    private JCheckBox skipExistingCheckBox;

    private JButton startButton;
    private JButton stopButton;
    private JButton historyManagerButton;
    private JButton updateYtDlpButton;
    private JProgressBar overallProgressBar;
    private JLabel overallStatusLabel;

    private TrackTablePanel trackTablePanel;
    private LogConsolePanel logConsolePanel;

    // Các trường vòng đời cửa sổ chỉ được đọc và ghi trên EDT.
    private ProcessExecutor activeTask;
    private boolean closeWhenIdle;
    private boolean closeConfirmationOpen;
    private Runnable deferredOutcome;
    private final UserPreferencesStore preferencesStore;
    private final UserPreferencesStore.Preferences initialPreferences;
    private boolean preferenceWarningLogged;

    public MainFrame() {
        this(new UserPreferencesStore());
    }

    MainFrame(UserPreferencesStore preferencesStore) {
        this.preferencesStore = preferencesStore == null ? new UserPreferencesStore() : preferencesStore;
        initialPreferences = this.preferencesStore.load();
        initWindow();
        initComponents();
        initListeners();
        updateControlStates();
        checkEnvironmentOnStartup();
    }

    private void initWindow() {
        setTitle("YouTube Auto Save - Tải & Ghép Nhạc Tự Động (Local)");
        setSize(980, 680);
        setMinimumSize(new Dimension(840, 560));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
    }

    private void initComponents() {
        setLayout(new BorderLayout());

        JPanel topControlPanel = new JPanel(new GridBagLayout());
        topControlPanel.setBorder(new EmptyBorder(12, 12, 8, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Hàng 0: Nhập URL YouTube
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0;
        JLabel urlLabel = new JLabel("Link YouTube:");
        urlLabel.setFont(urlLabel.getFont().deriveFont(Font.BOLD));
        topControlPanel.add(urlLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        urlField = new JTextField();
        urlField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,
                "Dán link bài hát hoặc link danh sách phát YouTube tại đây...");
        topControlPanel.add(urlField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        pasteUrlButton = new JButton("Dán link");
        pasteUrlButton.setFocusable(false);
        topControlPanel.add(pasteUrlButton, gbc);

        // Hàng 1: Đường dẫn lưu Local
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0;
        JLabel dirLabel = new JLabel("Thư mục lưu:");
        dirLabel.setFont(dirLabel.getFont().deriveFont(Font.BOLD));
        topControlPanel.add(dirLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        saveDirField = new JTextField(AppConfig.DEFAULT_SAVE_DIR);
        saveDirField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Chọn thư mục lưu trên ổ đĩa cục bộ");
        topControlPanel.add(saveDirField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        JPanel dirButtonsPanel = new JPanel(new GridLayout(1, 2, 6, 0));
        browseDirButton = new JButton("Chọn...");
        browseDirButton.setFocusable(false);
        openDirButton = new JButton("Mở thư mục");
        openDirButton.setFocusable(false);
        dirButtonsPanel.add(browseDirButton);
        dirButtonsPanel.add(openDirButton);
        topControlPanel.add(dirButtonsPanel, gbc);

        // Hàng 2: Tùy chọn định dạng & ghép file
        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.weightx = 0;
        JLabel formatLabel = new JLabel("Định dạng:");
        formatLabel.setFont(formatLabel.getFont().deriveFont(Font.BOLD));
        topControlPanel.add(formatLabel, gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        JPanel optionsPanel = new JPanel(new GridLayout(4, 1, 0, 2));
        JPanel formatButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JPanel audioOptions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JPanel mergeOptions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JPanel resumeOptions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));

        mp3Radio = new JRadioButton("MP3 (Chỉ âm thanh)", initialPreferences.format() == DownloadFormat.MP3);
        mp4Radio = new JRadioButton(DownloadFormat.MP4.getDisplayLabel(), false);
        mp4Radio.setSelected(initialPreferences.format() == DownloadFormat.MP4);
        ButtonGroup formatGroup = new ButtonGroup();
        formatGroup.add(mp3Radio);
        formatGroup.add(mp4Radio);

        mergeMp3CheckBox = new JCheckBox("Ghép tất cả file MP3 thành 1 file duy nhất",
                initialPreferences.mergeMp3());
        deleteSinglesAfterMergeCheckBox = new JCheckBox("Xóa file MP3 lẻ sau khi ghép",
                initialPreferences.deleteSinglesAfterMerge());
        audioBitrateBox = new JComboBox<>(new String[]{"128K", "192K", "320K"});
        audioBitrateBox.setSelectedItem(initialPreferences.audioBitrate());
        embedThumbnailCheckBox = new JCheckBox("Nhúng ảnh bìa MP3", initialPreferences.embedThumbnail());
        skipExistingCheckBox = new JCheckBox("Bỏ qua bài đã tải hoàn tất", initialPreferences.skipExisting());

        formatButtons.add(mp3Radio);
        formatButtons.add(mp4Radio);
        audioOptions.add(new JLabel("Bitrate MP3:"));
        audioOptions.add(audioBitrateBox);
        audioOptions.add(embedThumbnailCheckBox);
        mergeOptions.add(mergeMp3CheckBox);
        mergeOptions.add(deleteSinglesAfterMergeCheckBox);
        resumeOptions.add(skipExistingCheckBox);
        optionsPanel.add(formatButtons);
        optionsPanel.add(audioOptions);
        optionsPanel.add(mergeOptions);
        optionsPanel.add(resumeOptions);
        topControlPanel.add(optionsPanel, gbc);

        // Hàng 3: Nút điều khiển & Thanh tiến trình tổng
        gbc.gridx = 0;
        gbc.gridy = 3;
        gbc.gridwidth = 3;
        gbc.weightx = 1.0;
        JPanel actionPanel = new JPanel(new BorderLayout(12, 0));
        actionPanel.setBorder(new EmptyBorder(6, 0, 0, 0));

        JPanel actionButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        startButton = new JButton("Bắt đầu tải");
        startButton.setFont(startButton.getFont().deriveFont(Font.BOLD, 13f));
        startButton.setBackground(new Color(24, 119, 242));
        startButton.setForeground(Color.WHITE);
        startButton.setFocusable(false);

        stopButton = new JButton("Dừng lại");
        stopButton.setFont(stopButton.getFont().deriveFont(Font.BOLD, 13f));
        stopButton.setEnabled(false);
        stopButton.setFocusable(false);

        historyManagerButton = new JButton("Lịch sử tải");
        historyManagerButton.setFocusable(false);

        updateYtDlpButton = new JButton("Cập nhật yt-dlp");
        updateYtDlpButton.setFocusable(false);

        actionButtons.add(startButton);
        actionButtons.add(stopButton);
        actionButtons.add(historyManagerButton);
        actionButtons.add(updateYtDlpButton);

        JPanel progressWrapper = new JPanel(new BorderLayout(0, 3));
        overallStatusLabel = new JLabel("Sẵn sàng.");
        overallStatusLabel.setFont(overallStatusLabel.getFont().deriveFont(12f));

        overallProgressBar = new JProgressBar(0, 100);
        overallProgressBar.setStringPainted(true);
        overallProgressBar.setString("0%");
        overallProgressBar.setPreferredSize(new Dimension(200, 22));

        progressWrapper.add(overallStatusLabel, BorderLayout.NORTH);
        progressWrapper.add(overallProgressBar, BorderLayout.CENTER);

        actionPanel.add(actionButtons, BorderLayout.WEST);
        actionPanel.add(progressWrapper, BorderLayout.CENTER);
        topControlPanel.add(actionPanel, gbc);

        // Khu vực trung tâm: Bảng danh sách bài hát + Console Log
        trackTablePanel = new TrackTablePanel();
        logConsolePanel = new LogConsolePanel();
        trackTablePanel.setMinimumSize(new Dimension(0, 120));
        logConsolePanel.setMinimumSize(new Dimension(0, 90));

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, trackTablePanel, logConsolePanel);
        splitPane.setResizeWeight(0.68);
        splitPane.setDividerSize(6);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                splitPane.setDividerLocation(0.68);
            }
        });

        add(topControlPanel, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
    }

    private void initListeners() {
        pasteUrlButton.addActionListener(e -> pasteFromClipboard());
        browseDirButton.addActionListener(e -> chooseSaveDirectory());
        openDirButton.addActionListener(e -> openSaveDirectory());

        mp3Radio.addActionListener(e -> {
            updateOptionStates();
            saveUserPreferences();
        });
        mp4Radio.addActionListener(e -> {
            updateOptionStates();
            saveUserPreferences();
        });
        mergeMp3CheckBox.addActionListener(e -> {
            updateOptionStates();
            saveUserPreferences();
        });
        audioBitrateBox.addActionListener(e -> saveUserPreferences());
        embedThumbnailCheckBox.addActionListener(e -> saveUserPreferences());
        deleteSinglesAfterMergeCheckBox.addActionListener(e -> saveUserPreferences());
        skipExistingCheckBox.addActionListener(e -> saveUserPreferences());

        startButton.addActionListener(e -> handleStartDownload());
        stopButton.addActionListener(e -> handleStopDownload());
        historyManagerButton.addActionListener(e -> openHistoryManager());
        updateYtDlpButton.addActionListener(e -> handleUpdateYtDlp());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                handleWindowClosing();
            }
        });
    }

    private void handleWindowClosing() {
        if (closeWhenIdle || closeConfirmationOpen) {
            return;
        }
        if (activeTask == null) {
            saveUserPreferences();
            dispose();
            return;
        }

        saveUserPreferences();

        closeConfirmationOpen = true;
        int choice = JOptionPane.showConfirmDialog(
                this,
                "Bạn có muốn dừng tác vụ đang chạy và thoát không?",
                "Xác nhận thoát",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        closeConfirmationOpen = false;
        Runnable outcome = deferredOutcome;
        deferredOutcome = null;
        if (choice == JOptionPane.YES_OPTION) {
            closeWhenIdle = true;
            if (activeTask == null) {
                dispose();
            } else {
                handleStopDownload();
            }
        } else if (outcome != null) {
            outcome.run();
        }
    }

    private void checkEnvironmentOnStartup() {
        logConsolePanel.appendLog(AppConfig.DEFAULT_SAVE_DIR.isBlank()
                ? "Thư mục lưu mặc định không khả dụng. Hãy chọn một thư mục trên ổ đĩa cục bộ."
                : "Thư mục lưu cục bộ mặc định: " + AppConfig.DEFAULT_SAVE_DIR);
        if (!preferencesStore.getLastWarning().isBlank()) {
            logConsolePanel.appendLog(preferencesStore.getLastWarning());
        }
        String invalidTools = AppConfig.getMissingToolsMessage();
        if (!invalidTools.isEmpty()) {
            logConsolePanel.appendLog("Công cụ lõi cần được kiểm tra.\n" + invalidTools);
        } else {
            logConsolePanel.appendLog("Đã sẵn sàng yt-dlp.exe và ffmpeg.exe.");
        }
    }

    private void updateOptionStates() {
        boolean canMerge = mp3Radio.isSelected() && activeTask == null;
        audioBitrateBox.setEnabled(canMerge);
        embedThumbnailCheckBox.setEnabled(canMerge);
        mergeMp3CheckBox.setEnabled(canMerge);
        deleteSinglesAfterMergeCheckBox.setEnabled(canMerge && mergeMp3CheckBox.isSelected());
        skipExistingCheckBox.setEnabled(activeTask == null);
    }

    private void pasteFromClipboard() {
        try {
            if (Toolkit.getDefaultToolkit().getSystemClipboard().isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                String text = (String) Toolkit.getDefaultToolkit().getSystemClipboard()
                        .getData(DataFlavor.stringFlavor);
                if (text != null) {
                    urlField.setText(text.trim());
                }
            }
        } catch (Exception ex) {
            logConsolePanel.appendLog("Không thể đọc dữ liệu từ Clipboard: " + ex.getMessage());
        }
    }

    private void chooseSaveDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn thư mục lưu file trên máy");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);

        File currentDir = new File(saveDirField.getText().trim());
        if (currentDir.exists()) {
            chooser.setCurrentDirectory(currentDir);
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            saveDirField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void openSaveDirectory() {
        try {
            String requestedDirectory = saveDirField.getText().strip();
            Path path = LocalFiles.createSaveDirectory(
                    requestedDirectory.isEmpty() ? AppConfig.DEFAULT_SAVE_DIR : requestedDirectory);
            Desktop.getDesktop().open(path.toFile());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Không thể mở thư mục: " + ex.getMessage(),
                    "Lỗi mở thư mục",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void openHistoryManager() {
        if (activeTask != null) {
            return;
        }
        try {
            String requestedDirectory = saveDirField.getText().strip();
            Path root = LocalFiles.createSaveDirectory(
                    requestedDirectory.isEmpty() ? AppConfig.DEFAULT_SAVE_DIR : requestedDirectory);
            new DownloadHistoryDialog(this, root).setVisible(true);
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(this,
                    "Không thể mở lịch sử tải cục bộ: " + e.getMessage(),
                    "Lỗi lịch sử", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveUserPreferences() {
        if (audioBitrateBox == null) {
            return;
        }
        UserPreferencesStore.Preferences preferences = new UserPreferencesStore.Preferences(
                mp4Radio.isSelected() ? DownloadFormat.MP4 : DownloadFormat.MP3,
                String.valueOf(audioBitrateBox.getSelectedItem()),
                embedThumbnailCheckBox.isSelected(),
                skipExistingCheckBox.isSelected(),
                mergeMp3CheckBox.isSelected(),
                deleteSinglesAfterMergeCheckBox.isSelected()
        );
        try {
            preferencesStore.save(preferences);
            preferenceWarningLogged = false;
        } catch (IOException | RuntimeException e) {
            if (!preferenceWarningLogged) {
                logConsolePanel.appendLog("Không thể lưu tùy chọn vào AppData cục bộ: " + e.getMessage());
                preferenceWarningLogged = true;
            }
        }
    }

    private void handleStartDownload() {
        if (activeTask != null) {
            return;
        }

        String invalidTools = AppConfig.getMissingToolsMessage();
        if (!invalidTools.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Công cụ thực thi lõi cần được kiểm tra.\n" + invalidTools
                            + "\nVui lòng đặt yt-dlp.exe và ffmpeg.exe vào thư mục tools\\ của dự án.",
                    "Lỗi công cụ lõi",
                    JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        String rawUrl = urlField.getText().trim();
        UrlParser.ParsedUrl parsedUrl = UrlParser.parse(rawUrl);

        if (parsedUrl.type() == UrlParser.UrlType.INVALID) {
            JOptionPane.showMessageDialog(
                    this,
                    "Link YouTube không hợp lệ. Vui lòng kiểm tra lại URL bài hát hoặc danh sách phát.",
                    "URL không hợp lệ",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        String targetUrl = resolveTargetUrlWithUserPrompt(parsedUrl);
        if (targetUrl == null) {
            return;
        }

        String baseSaveDir = saveDirField.getText().trim();
        if (baseSaveDir.isEmpty()) {
            baseSaveDir = AppConfig.DEFAULT_SAVE_DIR;
            if (baseSaveDir.isBlank()) {
                JOptionPane.showMessageDialog(this,
                        "Hãy chọn thư mục lưu trên ổ đĩa cục bộ.", "Chưa chọn thư mục lưu",
                        JOptionPane.WARNING_MESSAGE);
                saveDirField.requestFocusInWindow();
                return;
            }
            saveDirField.setText(baseSaveDir);
        }

        DownloadFormat format = mp3Radio.isSelected() ? DownloadFormat.MP3 : DownloadFormat.MP4;
        String audioBitrate = (String) audioBitrateBox.getSelectedItem();
        boolean embedThumbnail = format == DownloadFormat.MP3 && embedThumbnailCheckBox.isSelected();
        boolean skipExisting = skipExistingCheckBox.isSelected();
        boolean shouldMergeMp3 = (format == DownloadFormat.MP3) && mergeMp3CheckBox.isSelected();
        boolean deleteSinglesAfterMerge = shouldMergeMp3 && deleteSinglesAfterMergeCheckBox.isSelected();

        ProcessExecutor task = new ProcessExecutor();
        activeTask = task;
        updateControlStates();
        trackTablePanel.clear();
        overallProgressBar.setValue(0);
        overallProgressBar.setString("Đang phân tích...");
        overallStatusLabel.setText("Đang lấy thông tin từ YouTube...");

        final String finalBaseSaveDir = baseSaveDir;

        Thread workerThread = new Thread(() -> runPipeline(
                task,
                targetUrl,
                finalBaseSaveDir,
                format,
                audioBitrate,
                embedThumbnail,
                skipExisting,
                shouldMergeMp3,
                deleteSinglesAfterMerge
        ), "AutoSave-Worker");
        workerThread.start();
    }

    private String resolveTargetUrlWithUserPrompt(UrlParser.ParsedUrl parsedUrl) {
        if (parsedUrl.type() == UrlParser.UrlType.HYBRID_VIDEO_IN_PLAYLIST) {
            Object[] options = {
                    "Tải toàn bộ Playlist",
                    "Chỉ tải 1 bài này",
                    "Hủy"
            };
            int choice = JOptionPane.showOptionDialog(
                    this,
                    "Link bạn dán đang mở một bài hát nằm trong Danh sách phát.\nBạn muốn tải toàn bộ danh sách hay chỉ tải riêng bài hát này?",
                    "Phát hiện link kết hợp",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    options,
                    options[0]
            );

            if (choice == 0) {
                return parsedUrl.buildPlaylistUrl();
            } else if (choice == 1) {
                return parsedUrl.buildSingleVideoUrl();
            } else {
                return null;
            }
        }

        return parsedUrl.type() == UrlParser.UrlType.PLAYLIST_ONLY
                ? parsedUrl.buildPlaylistUrl()
                : parsedUrl.buildSingleVideoUrl();
    }

    private void runPipeline(
            ProcessExecutor task,
            String targetUrl,
            String baseSaveDir,
            DownloadFormat format,
            String audioBitrate,
            boolean embedThumbnail,
            boolean skipExisting,
            boolean shouldMergeMp3,
            boolean deleteSinglesAfterMerge
    ) {
        Runnable outcome = () -> { };
        try {
            YoutubeMetadataService metadataService = new YoutubeMetadataService(task);
            DownloadService downloadService = new DownloadService(task);
            PlaylistInfo playlistInfo = metadataService.fetchMetadata(targetUrl, logConsolePanel::appendLog);
            if (task.isCancelled()) {
                return;
            }
            int totalTracks = playlistInfo.getTotalTracks();
            if (totalTracks == 0) {
                logConsolePanel.appendLog("Không tìm thấy video nào khả dụng để tải.");
                outcome = () -> setOverallProgress(0, 0, "Không có bài hát nào để tải.");
                return;
            }

            trackTablePanel.setTracks(playlistInfo.getTracks());
            SwingUtilities.invokeLater(() -> {
                if (activeTask == task && !task.isCancelled()) {
                    setOverallProgress(0, totalTracks, String.format("Đang chuẩn bị tải %d bài (%s)...",
                            totalTracks, format.getExtension().toUpperCase(Locale.ROOT)));
                }
            });

            Path targetDirectory = downloadService.resolveTargetDirectory(baseSaveDir, playlistInfo);
            logConsolePanel.appendLog("Thư mục lưu đích: " + targetDirectory);

            SwingUtilities.invokeLater(() -> {
                if (activeTask == task && !task.isCancelled()) {
                    setOverallProgress(0, totalTracks, "Đang kiểm tra lịch sử và tệp cục bộ...");
                }
            });
            DownloadPlan downloadPlan = downloadService.createDownloadPlan(
                    playlistInfo, targetDirectory, format, audioBitrate, embedThumbnail, skipExisting,
                    logConsolePanel::appendLog);
            if (task.isCancelled()) {
                return;
            }
            logConsolePanel.appendLog(String.format(
                    "Xem trước: %d bài duy nhất, %d bài đã có, %d bài mới, %d bài trùng, %d bài không khả dụng.",
                    downloadPlan.getUniqueAvailableCount(), downloadPlan.getAlreadyDownloadedCount(),
                    downloadPlan.getPlannedDownloadCount(), downloadPlan.getDuplicateTracks().size(),
                    downloadPlan.getUnavailableCount()));
            if (playlistInfo.isPlaylist() && !confirmDownloadPlan(downloadPlan, playlistInfo.getTitle())) {
                playlistInfo.getTracks().stream()
                        .filter(track -> track.getStatus() == DownloadStatus.WAITING)
                        .forEach(track -> track.setStatus(DownloadStatus.CANCELLED));
                trackTablePanel.refreshTracks();
                outcome = () -> {
                    overallStatusLabel.setText("Đã hủy sau khi xem trước playlist.");
                    logConsolePanel.appendLog("Đã hủy trước khi tải theo lựa chọn của người dùng.");
                };
                return;
            }
            if (task.isCancelled()) {
                return;
            }
            downloadPlan.markDuplicateTracksSkipped();
            trackTablePanel.refreshTracks();

            AtomicInteger processed = new AtomicInteger();
            Set<TrackItem> processedTracks = ConcurrentHashMap.newKeySet();
            downloadService.downloadAll(
                    downloadPlan,
                    updatedTrack -> {
                        trackTablePanel.refreshTracks();
                        switch (updatedTrack.getStatus()) {
                            case COMPLETED, FAILED, SKIPPED, DUPLICATE -> {
                                if (processedTracks.add(updatedTrack)) {
                                    processed.incrementAndGet();
                                    SwingUtilities.invokeLater(() -> {
                                        if (activeTask == task && !task.isCancelled()) {
                                            int count = processed.get();
                                            setOverallProgress(count, totalTracks,
                                                    String.format("Tiến độ: %d / %d bài đã xử lý", count, totalTracks));
                                        }
                                    });
                                }
                            }
                            default -> { }
                        }
                    },
                    logConsolePanel::appendLog
            );

            if (task.isCancelled()) {
                return;
            }

            Path mergedFile = null;
            if (shouldMergeMp3 && playlistInfo.isPlaylist()) {
                SwingUtilities.invokeLater(() -> {
                    if (activeTask == task && !task.isCancelled()) {
                        overallStatusLabel.setText("Đang ghép các file MP3 thành 1 file duy nhất...");
                    }
                });
                mergedFile = new AudioMergeService(task).mergePlaylistMp3(
                        playlistInfo,
                        targetDirectory,
                        deleteSinglesAfterMerge,
                        audioBitrate,
                        logConsolePanel::appendLog
                );
            }

            long completed = playlistInfo.getCompletedCount();
            long failedOrSkipped = playlistInfo.getFailedCount();
            Path finalMergedFile = mergedFile;
            outcome = () -> showCompletion(targetDirectory, finalMergedFile, completed, totalTracks, failedOrSkipped);
        } catch (InterruptedException e) {
            task.cancelAll();
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logConsolePanel.appendLog("Lỗi thực thi: " + e.getMessage());
            outcome = () -> {
                overallStatusLabel.setText("Đã xảy ra lỗi trong quá trình xử lý.");
                JOptionPane.showMessageDialog(
                        this,
                        "Đã xảy ra lỗi:\n" + e.getMessage(),
                        "Lỗi thực thi",
                        JOptionPane.ERROR_MESSAGE
                );
            };
        } finally {
            Runnable finalOutcome = outcome;
            SwingUtilities.invokeLater(() -> finishTask(task, finalOutcome));
        }
    }

    private boolean confirmDownloadPlan(DownloadPlan plan, String playlistTitle) throws InterruptedException {
        AtomicReference<Boolean> confirmed = new AtomicReference<>(false);
        try {
            SwingUtilities.invokeAndWait(() -> confirmed.set(JOptionPane.showConfirmDialog(
                    this,
                    buildDownloadPlanMessage(plan, playlistTitle),
                    "Xem trước playlist",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE
            ) == JOptionPane.YES_OPTION));
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("Không thể hiển thị phần xem trước playlist.", e.getCause());
        }
        return confirmed.get();
    }

    private String buildDownloadPlanMessage(DownloadPlan plan, String playlistTitle) {
        StringBuilder message = new StringBuilder();
        message.append("Playlist: ").append(playlistTitle).append("\n\n");
        message.append("Tổng số mục: ").append(plan.getTotalTrackCount()).append('\n');
        message.append("Bài duy nhất khả dụng: ").append(plan.getUniqueAvailableCount()).append('\n');
        message.append("Đã có tệp hợp lệ, sẽ bỏ qua: ").append(plan.getAlreadyDownloadedCount()).append('\n');
        message.append("Sẽ tải mới: ").append(plan.getPlannedDownloadCount()).append('\n');
        message.append("Mục trùng sẽ bỏ qua: ").append(plan.getDuplicateTracks().size()).append('\n');
        message.append("Mục ẩn/xóa hoặc không khả dụng: ").append(plan.getUnavailableCount()).append('\n');
        message.append("\nThư mục lưu: ").append(plan.getTargetDirectory());

        List<DownloadService.DuplicateTrack> duplicates = plan.getDuplicateTracks();
        if (!duplicates.isEmpty()) {
            message.append("\n\nCác mục trùng:");
            int displayed = Math.min(duplicates.size(), 8);
            for (int i = 0; i < displayed; i++) {
                DownloadService.DuplicateTrack duplicate = duplicates.get(i);
                message.append("\n• #").append(duplicate.duplicate().getIndex())
                        .append(" trùng với #").append(duplicate.firstOccurrence().getIndex())
                        .append(" — ").append(duplicate.duplicate().getOriginalTitle());
            }
            if (duplicates.size() > displayed) {
                message.append("\n… và ").append(duplicates.size() - displayed).append(" mục trùng khác.");
            }
        }
        message.append("\n\nBạn muốn tiếp tục không?");
        return message.toString();
    }

    private void showCompletion(Path directory, Path mergedFile, long completed, int total, long failedOrSkipped) {
        String summary = String.format("Hoàn tất! Thành công: %d/%d | Lỗi/Bỏ qua: %d",
                completed, total, failedOrSkipped);
        setOverallProgress(total, total, summary);
        logConsolePanel.appendLog(summary);

        StringBuilder dialog = new StringBuilder("Quá trình xử lý đã hoàn tất!\n\n");
        dialog.append(String.format("- Thành công: %d / %d bài\n", completed, total));
        if (failedOrSkipped > 0) {
            dialog.append(String.format("- Lỗi / Bỏ qua: %d bài (xem chi tiết trong nhật ký)\n", failedOrSkipped));
        }
        dialog.append("- Thư mục lưu: ").append(directory).append('\n');
        if (mergedFile != null) {
            dialog.append("- File MP3 ghép tổng: ").append(mergedFile.getFileName()).append('\n');
        }
        JOptionPane.showMessageDialog(this, dialog.toString(), "Hoàn tất tác vụ", JOptionPane.INFORMATION_MESSAGE);
    }

    private void finishTask(ProcessExecutor task, Runnable outcome) {
        activeTask = null;
        updateControlStates();
        if (closeWhenIdle) {
            dispose();
        } else if (task.isCancelled()) {
            overallStatusLabel.setText("Đã dừng tác vụ.");
            if (overallProgressBar.getValue() == 0) {
                overallProgressBar.setString("0%");
            }
            logConsolePanel.appendLog("Đã dừng tác vụ.");
        } else if (closeConfirmationOpen) {
            deferredOutcome = outcome;
        } else {
            outcome.run();
        }
    }

    private void handleUpdateYtDlp() {
        if (activeTask != null) {
            return;
        }
        Path updater = Path.of(AppConfig.YT_DLP_PATH);
        try {
            if (!java.nio.file.Files.isRegularFile(updater) || java.nio.file.Files.size(updater) == 0) {
                JOptionPane.showMessageDialog(this,
                        "Không tìm thấy yt-dlp.exe hợp lệ tại:\n" + updater,
                        "Không thể cập nhật", JOptionPane.ERROR_MESSAGE);
                return;
            }
        } catch (java.io.IOException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Không thể cập nhật", JOptionPane.ERROR_MESSAGE);
            return;
        }

        ProcessExecutor task = new ProcessExecutor();
        activeTask = task;
        updateControlStates();
        overallStatusLabel.setText("Đang kiểm tra bản cập nhật yt-dlp...");
        Thread updaterThread = new Thread(() -> runYtDlpUpdate(task), "AutoSave-YtDlp-Updater");
        updaterThread.start();
    }

    private void runYtDlpUpdate(ProcessExecutor task) {
        Runnable outcome = () -> { };
        try {
            String previousVersion = getYtDlpVersion(task);
            if (task.isCancelled()) {
                return;
            }
            logConsolePanel.appendLog("Bắt đầu cập nhật yt-dlp. Phiên bản hiện tại: " + previousVersion);
            ProcessExecutor.ProcessResult update = task.execute(
                    java.util.List.of(AppConfig.YT_DLP_PATH, "--ignore-config", "--encoding", "utf-8", "-U"),
                    null, logConsolePanel::appendLog, null);
            if (task.isCancelled() || update.cancelled()) {
                return;
            }
            if (!update.isSuccess()) {
                String details = update.output().isBlank()
                        ? "Mã thoát " + update.exitCode()
                        : update.output().strip();
                throw new java.io.IOException("Không thể cập nhật yt-dlp.\n" + details);
            }

            String currentVersion = getYtDlpVersion(task);
            if (task.isCancelled()) {
                return;
            }
            outcome = () -> {
                overallStatusLabel.setText("Đã kiểm tra cập nhật yt-dlp.");
                JOptionPane.showMessageDialog(this,
                        "Phiên bản trước: " + previousVersion + "\nPhiên bản hiện tại: " + currentVersion,
                        "Cập nhật yt-dlp hoàn tất", JOptionPane.INFORMATION_MESSAGE);
            };
        } catch (InterruptedException e) {
            task.cancelAll();
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logConsolePanel.appendLog(e.getMessage());
            outcome = () -> {
                overallStatusLabel.setText("Cập nhật yt-dlp thất bại.");
                JOptionPane.showMessageDialog(this, e.getMessage(), "Lỗi cập nhật yt-dlp",
                        JOptionPane.ERROR_MESSAGE);
            };
        } finally {
            Runnable finalOutcome = outcome;
            SwingUtilities.invokeLater(() -> finishTask(task, finalOutcome));
        }
    }

    private String getYtDlpVersion(ProcessExecutor task) throws java.io.IOException, InterruptedException {
        ProcessExecutor.ProcessResult result = task.execute(
                java.util.List.of(AppConfig.YT_DLP_PATH, "--ignore-config", "--encoding", "utf-8", "--version"),
                null, null, null);
        if (result.cancelled() || task.isCancelled()) {
            return "";
        }
        if (!result.isSuccess() || result.output().isBlank()) {
            throw new java.io.IOException("Không thể đọc phiên bản yt-dlp.\n" + result.errorOutput());
        }
        return result.output().strip();
    }

    private void handleStopDownload() {
        if (activeTask == null || activeTask.isCancelled()) {
            return;
        }
        activeTask.cancelAll();
        updateControlStates();
        overallStatusLabel.setText("Đang dừng tác vụ...");
    }

    private void updateControlStates() {
        boolean running = activeTask != null;
        urlField.setEnabled(!running);
        pasteUrlButton.setEnabled(!running);
        saveDirField.setEnabled(!running);
        browseDirButton.setEnabled(!running);
        mp3Radio.setEnabled(!running);
        mp4Radio.setEnabled(!running);
        startButton.setEnabled(!running);
        stopButton.setEnabled(running && !activeTask.isCancelled());
        updateYtDlpButton.setEnabled(!running);
        historyManagerButton.setEnabled(!running);
        updateOptionStates();
    }

    private void setOverallProgress(int completed, int total, String statusText) {
        overallStatusLabel.setText(statusText);
        if (total <= 0) {
            overallProgressBar.setValue(0);
            overallProgressBar.setString("0%");
        } else {
            int percent = (int) Math.round((completed * 100.0) / total);
            overallProgressBar.setValue(percent);
            overallProgressBar.setString(String.format("%d/%d (%d%%)", completed, total, percent));
        }
    }
}
