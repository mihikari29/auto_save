package com.minh.autosave.ui;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;

import com.minh.autosave.service.DownloadHistoryService;

public final class DownloadHistoryDialog extends JDialog {

    private final DownloadHistoryService historyService = new DownloadHistoryService();
    private final Path rootDirectory;
    private final HistoryTableModel tableModel = new HistoryTableModel();
    private final JTable historyTable = new JTable(tableModel);
    private final JLabel summaryLabel = new JLabel("", SwingConstants.LEADING);
    private final JButton openFolderButton = new JButton("Mở thư mục");
    private final JButton removeEntryButton = new JButton("Xóa bản ghi");
    private final JButton removeMissingButton = new JButton("Dọn bản ghi thiếu");
    private final JButton removeCorruptButton = new JButton("Xóa lịch sử lỗi");
    private final JButton refreshButton = new JButton("Làm mới");
    private DownloadHistoryService.ScanResult scanResult;
    private boolean busy;

    public DownloadHistoryDialog(Window owner, Path rootDirectory) {
        super(owner, "Quản lý lịch sử tải cục bộ", ModalityType.APPLICATION_MODAL);
        this.rootDirectory = rootDirectory.toAbsolutePath().normalize();
        initComponents();
        refreshHistory();
    }

    private void initComponents() {
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));

        JPanel heading = new JPanel(new BorderLayout(4, 4));
        heading.add(new JLabel("Thư mục đang quản lý: " + rootDirectory), BorderLayout.NORTH);
        heading.add(summaryLabel, BorderLayout.SOUTH);
        heading.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 0, 10));

        historyTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyTable.setFillsViewportHeight(true);
        historyTable.setRowSorter(new TableRowSorter<>(tableModel));
        historyTable.getColumnModel().getColumn(0).setPreferredWidth(220);
        historyTable.getColumnModel().getColumn(1).setPreferredWidth(170);
        historyTable.getColumnModel().getColumn(2).setPreferredWidth(100);
        historyTable.getColumnModel().getColumn(3).setPreferredWidth(380);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        JButton closeButton = new JButton("Đóng");
        actions.add(openFolderButton);
        actions.add(removeEntryButton);
        actions.add(removeMissingButton);
        actions.add(removeCorruptButton);
        actions.add(refreshButton);
        actions.add(closeButton);
        actions.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 6, 6, 6));

        JLabel note = new JLabel("Chỉ xóa bản ghi lịch sử; các tệp âm thanh/video không bị xóa.");
        note.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 10, 2, 10));

        add(heading, BorderLayout.NORTH);
        add(new JScrollPane(historyTable), BorderLayout.CENTER);
        JPanel footer = new JPanel(new BorderLayout());
        footer.add(note, BorderLayout.NORTH);
        footer.add(actions, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);

        openFolderButton.addActionListener(event -> openSelectedFolder());
        removeEntryButton.addActionListener(event -> removeSelectedEntry());
        removeMissingButton.addActionListener(event -> removeMissingEntries());
        removeCorruptButton.addActionListener(event -> removeCorruptFiles());
        refreshButton.addActionListener(event -> refreshHistory());
        closeButton.addActionListener(event -> dispose());
        historyTable.getSelectionModel().addListSelectionListener(event -> updateActions());
        historyTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 2 && historyTable.getSelectedRow() >= 0) {
                    openSelectedFolder();
                }
            }
        });

        setMinimumSize(new Dimension(760, 380));
        setSize(960, 500);
        setLocationRelativeTo(getOwner());
    }

    private void refreshHistory() {
        runBackgroundOperation(
                () -> historyService.scan(rootDirectory),
                result -> {
                    scanResult = result;
                    tableModel.setEntries(result.entries());
                    String summary = String.format(Locale.ROOT,
                            "%d bản ghi · %d tệp có sẵn · %d tệp thiếu/không hợp lệ",
                            result.entries().size(), result.availableCount(), result.missingCount());
                    if (!result.corruptDirectories().isEmpty()) {
                        summary += " · " + result.corruptDirectories().size() + " lịch sử lỗi";
                    }
                    if (result.scanErrors() > 0) {
                        summary += " · không đọc được " + result.scanErrors() + " mục";
                    }
                    summaryLabel.setText(summary);
                },
                error -> {
                    scanResult = null;
                    tableModel.setEntries(List.of());
                    summaryLabel.setText("Không thể đọc lịch sử: " + error.getMessage());
                },
                "Đang quét lịch sử cục bộ..."
        );
    }

    private void updateActions() {
        DownloadHistoryService.Entry selected = getSelectedEntry();
        openFolderButton.setEnabled(!busy && selected != null
                && java.nio.file.Files.isDirectory(selected.historyDirectory()));
        removeEntryButton.setEnabled(!busy && selected != null);
        removeMissingButton.setEnabled(!busy && scanResult != null && scanResult.missingCount() > 0);
        removeCorruptButton.setEnabled(!busy && scanResult != null && !scanResult.corruptDirectories().isEmpty());
        refreshButton.setEnabled(!busy);
    }

    private DownloadHistoryService.Entry getSelectedEntry() {
        int selectedRow = historyTable.getSelectedRow();
        if (selectedRow < 0 || scanResult == null) {
            return null;
        }
        int modelRow = historyTable.convertRowIndexToModel(selectedRow);
        List<DownloadHistoryService.Entry> entries = scanResult.entries();
        return modelRow >= 0 && modelRow < entries.size() ? entries.get(modelRow) : null;
    }

    private void openSelectedFolder() {
        DownloadHistoryService.Entry entry = getSelectedEntry();
        if (entry == null) {
            return;
        }
        try {
            if (!Desktop.isDesktopSupported()) {
                throw new IOException("Windows Explorer không khả dụng trong môi trường này.");
            }
            Desktop.getDesktop().open(entry.historyDirectory().toFile());
        } catch (IOException | UnsupportedOperationException e) {
            JOptionPane.showMessageDialog(this, "Không thể mở thư mục: " + e.getMessage(),
                    "Lỗi mở thư mục", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void removeSelectedEntry() {
        DownloadHistoryService.Entry entry = getSelectedEntry();
        if (entry == null) {
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "Xóa bản ghi cho tệp \"" + entry.fileName() + "\"?\nTệp media sẽ được giữ nguyên.",
                "Xác nhận xóa bản ghi", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }
        runBackgroundOperation(
                () -> historyService.removeEntry(rootDirectory, entry),
                removed -> refreshHistory(),
                this::showOperationError,
                "Đang cập nhật lịch sử..."
        );
    }

    private void removeMissingEntries() {
        if (scanResult == null || scanResult.missingCount() == 0) {
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "Xóa " + scanResult.missingCount() + " bản ghi không còn tệp tương ứng?\nCác tệp media khác không bị ảnh hưởng.",
                "Dọn lịch sử cũ", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }
        runBackgroundOperation(
                () -> historyService.removeMissingEntries(rootDirectory),
                removed -> {
                    refreshHistory();
                    JOptionPane.showMessageDialog(this, "Đã xóa " + removed + " bản ghi cũ.",
                            "Đã dọn lịch sử", JOptionPane.INFORMATION_MESSAGE);
                },
                this::showOperationError,
                "Đang dọn bản ghi cũ..."
        );
    }

    private void removeCorruptFiles() {
        if (scanResult == null || scanResult.corruptDirectories().isEmpty()) {
            return;
        }
        int count = scanResult.corruptDirectories().size();
        int choice = JOptionPane.showConfirmDialog(this,
                "Xóa " + count + " tệp lịch sử bị hỏng để ứng dụng tạo lại khi tải tiếp?\nCác tệp media không bị ảnh hưởng.",
                "Xóa lịch sử bị hỏng", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }
        DownloadHistoryService.ScanResult resultToClean = scanResult;
        runBackgroundOperation(
                () -> historyService.removeCorruptHistoryFiles(rootDirectory, resultToClean),
                removed -> {
                    refreshHistory();
                    JOptionPane.showMessageDialog(this, "Đã xóa " + removed + " tệp lịch sử bị hỏng.",
                            "Đã dọn lịch sử", JOptionPane.INFORMATION_MESSAGE);
                },
                this::showOperationError,
                "Đang dọn lịch sử lỗi..."
        );
    }

    private <T> void runBackgroundOperation(
            Callable<T> operation,
            Consumer<T> onSuccess,
            Consumer<IOException> onFailure,
            String progressText
    ) {
        if (busy) {
            return;
        }
        busy = true;
        summaryLabel.setText(progressText);
        updateActions();
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return operation.call();
            }

            @Override
            protected void done() {
                busy = false;
                try {
                    onSuccess.accept(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    onFailure.accept(new IOException("Đã dừng thao tác lịch sử.", e));
                } catch (ExecutionException | CancellationException e) {
                    Throwable cause = e instanceof ExecutionException && e.getCause() != null
                            ? e.getCause() : e;
                    onFailure.accept(cause instanceof IOException io
                            ? io : new IOException(cause.getMessage(), cause));
                } finally {
                    updateActions();
                }
            }
        }.execute();
    }

    private void showOperationError(IOException error) {
        JOptionPane.showMessageDialog(this, "Không thể cập nhật lịch sử: " + error.getMessage(),
                "Lỗi lịch sử", JOptionPane.ERROR_MESSAGE);
        refreshHistory();
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kibibytes = bytes / 1024.0;
        if (kibibytes < 1024) {
            return String.format(Locale.ROOT, "%.1f KB", kibibytes);
        }
        return String.format(Locale.ROOT, "%.1f MB", kibibytes / 1024.0);
    }

    private static final class HistoryTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {"Tệp", "Trạng thái", "Dung lượng", "Thư mục"};
        private List<DownloadHistoryService.Entry> entries = List.of();

        private void setEntries(List<DownloadHistoryService.Entry> entries) {
            this.entries = List.copyOf(entries);
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            DownloadHistoryService.Entry entry = entries.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> entry.fileName();
                case 1 -> entry.available() ? "Có tệp" : "Thiếu / không hợp lệ";
                case 2 -> entry.available() ? formatBytes(entry.sizeBytes()) : "—";
                case 3 -> entry.historyDirectory().toString();
                default -> "";
            };
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return false;
        }
    }
}
