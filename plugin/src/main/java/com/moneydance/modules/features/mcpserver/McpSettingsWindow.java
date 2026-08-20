package com.moneydance.modules.features.mcpserver;

import com.moneydance.modules.features.mcpserver.write.WriteAccess;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;

/**
 * A dashboard for managing the MCP Bridge.
 */
public class McpSettingsWindow extends JFrame {

    private final BridgeManager bridgeManager = new BridgeManager();
    private final JTextArea jsonArea;
    private final JCheckBox allowWrites = new JCheckBox("Allow AI agents to change this file");
    private final JLabel writeStatus = new JLabel();

    public McpSettingsWindow() {
        setTitle("AI Agent Bridge (MCP) Dashboard");
        setSize(550, 400);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel panel = new JPanel(new BorderLayout(15, 15));
        panel.setBorder(new EmptyBorder(20, 20, 20, 20));

        // Header
        JLabel header = new JLabel("MCP Server Configuration");
        header.setFont(new Font("SansSerif", Font.BOLD, 20));
        panel.add(header, BorderLayout.NORTH);

        // Content
        JPanel contentPanel = new JPanel(new BorderLayout(10, 10));
        
        String descText = "<html><body style='width: 400px;'>" +
                "To connect an AI agent (like Claude Desktop, Cursor, or Goose) to Moneydance, " +
                "copy the configuration block below into your agent's MCP settings.</body></html>";
        contentPanel.add(new JLabel(descText), BorderLayout.NORTH);

        jsonArea = new JTextArea();
        jsonArea.setEditable(false);
        jsonArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        jsonArea.setBackground(new Color(240, 240, 240));
        jsonArea.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Color.GRAY),
                BorderFactory.createEmptyBorder(10, 10, 10, 10)
        ));
        
        contentPanel.add(new JScrollPane(jsonArea), BorderLayout.CENTER);
        panel.add(contentPanel, BorderLayout.CENTER);

        // Footer / Actions
        JPanel footerPanel = new JPanel(new BorderLayout());
        
        JButton copyBtn = new JButton("Copy Configuration");
        copyBtn.setPreferredSize(new Dimension(250, 40));
        copyBtn.addActionListener(e -> copyToClipboard());
        
        footerPanel.add(buildWritePanel(), BorderLayout.NORTH);
        footerPanel.add(copyBtn, BorderLayout.CENTER);
        
        JLabel helpLabel = new JLabel("<html>Node.js: You need Node.js (version 18 or higher) to run the bridge proxy. " +
                "Download it from <font color='blue'><u>nodejs.org</u></font></html>");
        helpLabel.setCursor(new Cursor(Cursor.HAND_CURSOR));
        helpLabel.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                try {
                    Desktop.getDesktop().browse(new java.net.URI("https://nodejs.org/"));
                } catch (Exception ex) {
                    // Ignore or log
                }
            }
        });
        helpLabel.setBorder(new EmptyBorder(10, 0, 0, 0));
        footerPanel.add(helpLabel, BorderLayout.SOUTH);
        
        panel.add(footerPanel, BorderLayout.SOUTH);

        add(panel);
        
        refreshData();
    }

    /**
     * The write switch. Off whenever the extension loads or a data file is
     * opened or closed, so allowing changes is always a deliberate act.
     */
    private JPanel buildWritePanel() {
        JPanel panel = new JPanel(new BorderLayout(5, 5));
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Color.LIGHT_GRAY),
                new EmptyBorder(10, 0, 10, 0)));

        allowWrites.setSelected(WriteAccess.isUnlocked());
        allowWrites.addActionListener(e -> toggleWrites());

        writeStatus.setFont(new Font("SansSerif", Font.PLAIN, 11));
        updateWriteStatus();

        panel.add(allowWrites, BorderLayout.NORTH);
        panel.add(writeStatus, BorderLayout.CENTER);
        return panel;
    }

    private void toggleWrites() {
        if (!allowWrites.isSelected()) {
            WriteAccess.lock();
            updateWriteStatus();
            return;
        }

        int choice = JOptionPane.showConfirmDialog(this,
                "<html><body style='width: 360px;'>This lets a connected AI agent add, change and delete "
                        + "transactions and reminders in this file.<br><br>"
                        + "Every change is previewed first and has to be confirmed, deletions need a second "
                        + "confirmation, and a copy of your data folder is taken before the first change. "
                        + "Changes can be undone from Edit &gt; Undo.<br><br>"
                        + "Writing locks itself again when this file is closed.</body></html>",
                "Allow changes?", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);

        if (choice == JOptionPane.OK_OPTION) {
            WriteAccess.unlock();
        } else {
            allowWrites.setSelected(false);
        }
        updateWriteStatus();
    }

    private void updateWriteStatus() {
        if (!WriteAccess.isUnlocked()) {
            writeStatus.setForeground(new Color(0, 110, 60));
            writeStatus.setText("Read-only. Agents can read your data but cannot change it.");
            return;
        }
        writeStatus.setForeground(new Color(160, 60, 0));
        String backup = WriteAccess.backupPath();
        writeStatus.setText(backup == null
                ? "Changes allowed. A backup will be taken before the first one."
                : "Changes allowed. Backup: " + backup);
    }

    private void refreshData() {
        try {
            String path = bridgeManager.deployBridge();
            String json = bridgeManager.getClaudeConfigJson(path);
            jsonArea.setText(json);
        } catch (IOException e) {
            jsonArea.setText("Error deploying bridge: " + e.getMessage());
        }
    }

    private void copyToClipboard() {
        StringSelection selection = new StringSelection(jsonArea.getText());
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, selection);
        JOptionPane.showMessageDialog(this, 
                "Configuration copied!\n\nPaste this into your AI agent's config file and restart the agent.", 
                "Copied", JOptionPane.INFORMATION_MESSAGE);
    }
}
