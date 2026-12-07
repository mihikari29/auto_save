package com.minh.autosave.ui;

import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.Insets;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

public class LogConsolePanel extends JPanel {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final JTextArea logTextArea;
    private final StringBuilder pendingLog = new StringBuilder();
    private boolean flushQueued;

    public LogConsolePanel() {
        setLayout(new BorderLayout(0, 6));
        setBorder(new EmptyBorder(6, 10, 10, 10));

        JPanel headerPanel = new JPanel(new BorderLayout());
        JLabel titleLabel = new JLabel("Nhật ký xử lý (Console Log)");
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 12f));

        JButton clearButton = new JButton("Xóa log");
        clearButton.setFocusable(false);
        clearButton.setMargin(new Insets(2, 10, 2, 10));
        clearButton.addActionListener(e -> clear());

        headerPanel.add(titleLabel, BorderLayout.WEST);
        headerPanel.add(clearButton, BorderLayout.EAST);

        logTextArea = new JTextArea();
        logTextArea.setEditable(false);
        logTextArea.setLineWrap(true);
        logTextArea.setWrapStyleWord(true);
        logTextArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        logTextArea.setMargin(new Insets(6, 8, 6, 8));

        JScrollPane scrollPane = new JScrollPane(logTextArea);
        scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);

        add(headerPanel, BorderLayout.NORTH);
        add(scrollPane, BorderLayout.CENTER);
    }

    public void appendLog(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        String timestamp = LocalTime.now().format(TIME_FORMATTER);
        String formattedLine = String.format("[%s] %s%n", timestamp, message.trim());

        synchronized (pendingLog) {
            pendingLog.append(formattedLine);
            if (!flushQueued) {
                flushQueued = true;
                SwingUtilities.invokeLater(this::flushLogs);
            }
        }
    }

    private void flushLogs() {
        String text;
        synchronized (pendingLog) {
            text = pendingLog.toString();
            pendingLog.setLength(0);
            flushQueued = false;
        }
        logTextArea.append(text);
        logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
    }

    private void clear() {
        synchronized (pendingLog) {
            pendingLog.setLength(0);
        }
        logTextArea.setText("");
    }
}
