package com.minh.autosave.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;

import com.minh.autosave.model.DownloadStatus;
import com.minh.autosave.model.TrackItem;

public class TrackTablePanel extends JPanel {

    private final TrackTableModel tableModel;
    private final JTable trackTable;
    private final AtomicBoolean refreshPending = new AtomicBoolean();

    public TrackTablePanel() {
        setLayout(new BorderLayout(0, 6));
        setBorder(new EmptyBorder(6, 10, 4, 10));

        JLabel titleLabel = new JLabel("Danh sách bài hát / Video");
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 12f));

        tableModel = new TrackTableModel();
        trackTable = new JTable(tableModel);
        trackTable.setRowHeight(28);
        trackTable.setFillsViewportHeight(true);
        trackTable.setShowHorizontalLines(true);
        trackTable.setGridColor(new Color(230, 230, 230));
        trackTable.getTableHeader().setReorderingAllowed(false);
        trackTable.getTableHeader().setFont(trackTable.getTableHeader().getFont().deriveFont(Font.BOLD));

        configureColumns();

        JScrollPane scrollPane = new JScrollPane(trackTable);
        add(titleLabel, BorderLayout.NORTH);
        add(scrollPane, BorderLayout.CENTER);
    }

    private void configureColumns() {
        TableColumnModel columnModel = trackTable.getColumnModel();

        // Cột 0: STT
        columnModel.getColumn(0).setPreferredWidth(55);
        columnModel.getColumn(0).setMaxWidth(70);
        DefaultTableCellRenderer centerRenderer = new DefaultTableCellRenderer();
        centerRenderer.setHorizontalAlignment(SwingConstants.CENTER);
        columnModel.getColumn(0).setCellRenderer(centerRenderer);

        // Cột 1: Tên bài hát
        columnModel.getColumn(1).setPreferredWidth(430);

        // Cột 2: Thời lượng
        columnModel.getColumn(2).setPreferredWidth(85);
        columnModel.getColumn(2).setMaxWidth(100);
        columnModel.getColumn(2).setCellRenderer(centerRenderer);

        // Cột 3: Tiến độ (%)
        columnModel.getColumn(3).setPreferredWidth(140);
        columnModel.getColumn(3).setMaxWidth(170);
        columnModel.getColumn(3).setCellRenderer(new ProgressCellRenderer());

        // Cột 4: Trạng thái
        columnModel.getColumn(4).setPreferredWidth(155);
        columnModel.getColumn(4).setMaxWidth(190);
        columnModel.getColumn(4).setCellRenderer(new StatusCellRenderer());
    }

    public void setTracks(List<TrackItem> tracks) {
        List<TrackItem> snapshot = List.copyOf(tracks);
        SwingUtilities.invokeLater(() -> tableModel.setTracks(snapshot));
    }

    public void refreshTracks() {
        if (refreshPending.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                refreshPending.set(false);
                trackTable.repaint();
            });
        }
    }

    public void clear() {
        setTracks(List.of());
    }

    private static class TrackTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {
                "STT", "Tên bài hát / Video", "Thời lượng", "Tiến độ", "Trạng thái"
        };

        private List<TrackItem> tracks = List.of();

        public void setTracks(List<TrackItem> newTracks) {
            tracks = newTracks;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return tracks.size();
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
            TrackItem item = tracks.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> item.getIndex();
                case 1 -> item.getOriginalTitle();
                case 2 -> item.getFormattedDuration();
                case 3 -> item.getProgress();
                case 4 -> item.getStatus();
                default -> "";
            };
        }
    }

    private static class ProgressCellRenderer extends JProgressBar implements TableCellRenderer {

        public ProgressCellRenderer() {
            super(0, 100);
            setStringPainted(true);
            setBorder(new EmptyBorder(3, 6, 3, 6));
        }

        @Override
        public Component getTableCellRendererComponent(
                JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column
        ) {
            double progress = (value instanceof Number num) ? num.doubleValue() : 0.0;
            int intProgress = (int) Math.round(progress);
            setValue(intProgress);
            setString(String.format("%.1f%%", progress));
            return this;
        }
    }

    private static class StatusCellRenderer extends DefaultTableCellRenderer {

        public StatusCellRenderer() {
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        @Override
        public Component getTableCellRendererComponent(
                JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column
        ) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setFont(getFont().deriveFont(Font.BOLD, 12f));

            if (value instanceof DownloadStatus status) {
                setText(status.getDisplayText());
                if (!isSelected) {
                    setForeground(switch (status) {
                        case COMPLETED -> new Color(22, 130, 62);
                        case DOWNLOADING, CONVERTING -> new Color(18, 102, 204);
                        case FAILED -> new Color(198, 40, 40);
                        case SKIPPED, DUPLICATE, CANCELLED -> new Color(180, 110, 10);
                        case WAITING -> new Color(110, 115, 125);
                    });
                }
            }
            return this;
        }
    }
}
