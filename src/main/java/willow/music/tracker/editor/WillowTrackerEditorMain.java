package willow.music.tracker.editor;

import willow.music.tracker.examples.M5FullMixAndStemsDemoMain;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;

/**
 * M8 独立编曲器主窗口（WillowTracker 编曲工作室，全中文纯 Swing 界面，零第三方 UI 依赖）。
 *
 * <p>支持：钢琴卷帘与经典 Tracker 列表双视图、多轨编排时间轴、6-OP FM / 减法乐器可视化编辑与实时试听、
 * 跨 Pattern 对数/线性自动化编辑、五总线 500 ms 平滑交互混音台，以及 MIDI / DX7 .syx / .wtk / WAV 读写导出。
 */
public final class WillowTrackerEditorMain {

    private final EditorProjectModel model;
    private final JFrame frame;
    private final JLabel statusLabel = new JLabel("就绪");
    private final JLabel transportReadout = new JLabel("小节 001:1  |  复音: 00");
    private final JSpinner bpmSpinner;
    private final JToggleButton loopToggle;
    private final JButton playPauseBtn;

    private final PianoRollPanel pianoRollPanel;
    private final ArrangementPanel arrangementPanel;
    private final InstrumentEditorPanel instrumentEditorPanel;
    private final AutomationEditorPanel automationEditorPanel;
    private final BusMixerPanel busMixerPanel;

    private boolean syncingToolbar = false;

    public WillowTrackerEditorMain(Path initialFile) {
        EditorTheme.installLookAndFeel();
        this.model = new EditorProjectModel();

        if (initialFile != null) {
            try {
                String lower = initialFile.toString().toLowerCase();
                if (lower.endsWith(".mid") || lower.endsWith(".midi")) {
                    model.importMidiFile(initialFile);
                } else if (lower.endsWith(".wtk")) {
                    model.openWtk(initialFile);
                }
            } catch (Exception ex) {
                statusLabel.setText("加载初始文件失败：" + ex.getMessage());
            }
        }

        this.frame = new JFrame("WillowTracker 编曲工作室 — 纯 Java 合成器与 Tracker 引擎");
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setMinimumSize(new Dimension(1180, 780));
        frame.setPreferredSize(new Dimension(1340, 860));
        frame.getContentPane().setBackground(EditorTheme.BG_DARKEST);
        frame.setLayout(new BorderLayout(0, 4));

        // 1. Top Transport & File Toolbar
        JPanel toolbar = new JPanel(new BorderLayout(8, 0));
        toolbar.setBackground(EditorTheme.BG_PANEL);
        toolbar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, EditorTheme.GRID_LINE),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));

        JPanel leftControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        leftControls.setBackground(EditorTheme.BG_PANEL);

        playPauseBtn = EditorTheme.styledButton("▶ 播放", EditorTheme.ACCENT_GREEN);
        JButton stopBtn = EditorTheme.styledButton("■ 停止", null);
        loopToggle = EditorTheme.styledToggle("循环播放", EditorTheme.ACCENT_CYAN);
        loopToggle.setSelected(model.loopEnabled());

        bpmSpinner = new JSpinner(new SpinnerNumberModel(model.bpm(), 20.0, 300.0, 1.0));
        bpmSpinner.setPreferredSize(new Dimension(72, 26));

        transportReadout.setFont(EditorTheme.FONT_MONO.deriveFont(13f));
        transportReadout.setForeground(EditorTheme.ACCENT_AMBER);
        transportReadout.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 8));

        leftControls.add(playPauseBtn);
        leftControls.add(stopBtn);
        leftControls.add(loopToggle);
        leftControls.add(new JLabel(" 速度 (BPM)："));
        leftControls.add(bpmSpinner);
        leftControls.add(transportReadout);

        JPanel rightFiles = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightFiles.setBackground(EditorTheme.BG_PANEL);

        JButton newDemoBtn = EditorTheme.styledButton("原创示例", null);
        JButton importMidiBtn = EditorTheme.styledButton("导入 MIDI", EditorTheme.ACCENT_AMBER);
        JButton importDx7Btn = EditorTheme.styledButton("导入 DX7", null);
        JButton openWtkBtn = EditorTheme.styledButton("打开 .wtk", null);
        JButton saveWtkBtn = EditorTheme.styledButton("保存 .wtk", null);
        JButton exportWavBtn = EditorTheme.styledButton("导出 WAV", EditorTheme.ACCENT_CYAN);

        rightFiles.add(newDemoBtn);
        rightFiles.add(importMidiBtn);
        rightFiles.add(importDx7Btn);
        rightFiles.add(openWtkBtn);
        rightFiles.add(saveWtkBtn);
        rightFiles.add(exportWavBtn);

        toolbar.add(leftControls, BorderLayout.WEST);
        toolbar.add(rightFiles, BorderLayout.EAST);
        frame.add(toolbar, BorderLayout.NORTH);

        // 2. Center Tabs
        this.pianoRollPanel = new PianoRollPanel(model);
        this.arrangementPanel = new ArrangementPanel(model);
        this.instrumentEditorPanel = new InstrumentEditorPanel(model);
        this.automationEditorPanel = new AutomationEditorPanel(model);
        this.busMixerPanel = new BusMixerPanel(model);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(EditorTheme.FONT_BOLD);
        tabs.addTab("钢琴卷帘与 Pattern", pianoRollPanel);
        tabs.addTab("多轨编排时间轴", arrangementPanel);
        tabs.addTab("乐器与合成器设计", instrumentEditorPanel);
        tabs.addTab("跨 Pattern 自动化", automationEditorPanel);
        frame.add(tabs, BorderLayout.CENTER);

        // 3. Bottom Mixer + Status Bar
        JPanel bottomArea = new JPanel(new BorderLayout(0, 2));
        bottomArea.setBackground(EditorTheme.BG_DARKEST);
        bottomArea.add(busMixerPanel, BorderLayout.CENTER);

        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBackground(EditorTheme.BG_PANEL);
        statusBar.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        statusLabel.setForeground(EditorTheme.TEXT_SECONDARY);
        statusBar.add(statusLabel, BorderLayout.WEST);
        JLabel shortcutHint = new JLabel("快捷键：空格键 播放/暂停  |  48 kHz 立体声浮点渲染引擎");
        shortcutHint.setForeground(EditorTheme.TEXT_SECONDARY);
        statusBar.add(shortcutHint, BorderLayout.EAST);
        bottomArea.add(statusBar, BorderLayout.SOUTH);
        frame.add(bottomArea, BorderLayout.SOUTH);

        // Wire actions
        playPauseBtn.addActionListener(e -> togglePlayPause());
        stopBtn.addActionListener(e -> {
            model.stopPlayback();
            updatePlayButtonState();
            statusLabel.setText("已停止播放");
        });
        loopToggle.addActionListener(e -> {
            if (!syncingToolbar) model.setLoopEnabled(loopToggle.isSelected());
        });
        bpmSpinner.addChangeListener(e -> {
            if (!syncingToolbar) model.setBpm(((Number) bpmSpinner.getValue()).doubleValue());
        });

        newDemoBtn.addActionListener(e -> {
            model.loadModule(M5FullMixAndStemsDemoMain.buildOriginalFullShowcase(48_000, 0x57494C4C4F575452L, true));
            statusLabel.setText("已载入原创 10 轨 5 总线示例工程");
        });
        importMidiBtn.addActionListener(e -> onImportMidi());
        importDx7Btn.addActionListener(e -> onImportDx7());
        openWtkBtn.addActionListener(e -> onOpenWtk());
        saveWtkBtn.addActionListener(e -> onSaveWtk());
        exportWavBtn.addActionListener(e -> onExportWav());

        // Spacebar shortcut for Play/Pause
        frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "togglePlay");
        frame.getRootPane().getActionMap().put("togglePlay", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                togglePlayPause();
            }
        });

        // Model listener
        model.addListener(() -> SwingUtilities.invokeLater(this::refreshAllPanels));

        // 30 FPS UI timer for smooth playhead & stereo meter animation
        Timer uiTimer = new Timer(33, e -> {
            long tick = model.currentTick();
            long beat = tick / Math.max(1, model.ppq());
            long bar = (beat / 4) + 1;
            long beatInBar = (beat % 4) + 1;
            transportReadout.setText(String.format("小节 %03d:%d  |  活跃复音: %02d",
                    bar, beatInBar, model.activeVoices()));
            pianoRollPanel.repaintPlayhead();
            arrangementPanel.repaintPlayhead();
            automationEditorPanel.repaintPlayhead();
            busMixerPanel.repaintMeters();
        });
        uiTimer.start();

        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                uiTimer.stop();
                model.stopPlayback();
            }
        });

        refreshAllPanels();
        frame.pack();
        frame.setLocationRelativeTo(null);
    }

    private void togglePlayPause() {
        if (model.isPlaybackRunning()) {
            model.pausePlayback();
            statusLabel.setText("已暂停");
        } else {
            try {
                model.startPlayback();
                statusLabel.setText("正在实时播放：" + model.title());
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(frame, "无法打开音频输出设备：\n" + ex.getMessage(),
                        "音频设备错误", JOptionPane.ERROR_MESSAGE);
            }
        }
        updatePlayButtonState();
    }

    private void updatePlayButtonState() {
        if (model.isPlaybackRunning()) {
            playPauseBtn.setText("⏸ 暂停");
            playPauseBtn.setBackground(EditorTheme.ACCENT_AMBER);
        } else {
            playPauseBtn.setText("▶ 播放");
            playPauseBtn.setBackground(EditorTheme.ACCENT_GREEN);
        }
    }

    private void refreshAllPanels() {
        syncingToolbar = true;
        try {
            bpmSpinner.setValue(model.bpm());
            loopToggle.setSelected(model.loopEnabled());
            frame.setTitle("WillowTracker 编曲工作室 — " + model.title());
            updatePlayButtonState();
        } finally {
            syncingToolbar = false;
        }
        pianoRollPanel.refreshFromModel();
        arrangementPanel.refreshFromModel();
        instrumentEditorPanel.refreshFromModel();
        automationEditorPanel.refreshFromModel();
        busMixerPanel.refreshFromModel();
    }

    private void onImportMidi() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("导入标准 MIDI 文件 (.mid)");
        fc.setFileFilter(new FileNameExtensionFilter("MIDI 文件 (*.mid, *.midi)", "mid", "midi"));
        if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            try {
                Path p = fc.getSelectedFile().toPath();
                model.importMidiFile(p);
                statusLabel.setText("已导入并自动去重 MIDI：" + p.getFileName()
                        + "（独立 Pattern 数：" + model.patterns().size() + "）");
            } catch (Exception ex) {
                showError("导入 MIDI 失败", ex);
            }
        }
    }

    private void onImportDx7() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("导入 Yamaha DX7 SysEx 音色 (.syx)");
        fc.setFileFilter(new FileNameExtensionFilter("DX7 SysEx 文件 (*.syx)", "syx"));
        if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            try {
                Path p = fc.getSelectedFile().toPath();
                int count = model.importDx7Sysex(p);
                statusLabel.setText("已导入 " + count + " 个 DX7 FM 音色至乐器库：" + p.getFileName());
            } catch (Exception ex) {
                showError("导入 DX7 SysEx 失败", ex);
            }
        }
    }

    private void onOpenWtk() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("打开 WillowTracker 工程 (.wtk)");
        fc.setFileFilter(new FileNameExtensionFilter("WillowTracker 二进制工程 (*.wtk)", "wtk"));
        if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            try {
                Path p = fc.getSelectedFile().toPath();
                model.openWtk(p);
                statusLabel.setText("已打开工程：" + p.getFileName());
            } catch (Exception ex) {
                showError("打开 .wtk 工程失败", ex);
            }
        }
    }

    private void onSaveWtk() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("保存 WillowTracker 二进制工程 (.wtk)");
        fc.setFileFilter(new FileNameExtensionFilter("WillowTracker 二进制工程 (*.wtk)", "wtk"));
        if (fc.showSaveDialog(frame) == JFileChooser.APPROVE_OPTION) {
            try {
                Path p = fc.getSelectedFile().toPath();
                if (!p.toString().toLowerCase().endsWith(".wtk")) {
                    p = Path.of(p + ".wtk");
                }
                model.saveWtk(p);
                statusLabel.setText("已保存压缩工程：" + p.toAbsolutePath());
            } catch (Exception ex) {
                showError("保存 .wtk 工程失败", ex);
            }
        }
    }

    private void onExportWav() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("离线渲染导出 48 kHz 立体声 WAV");
        fc.setFileFilter(new FileNameExtensionFilter("WAV 音频文件 (*.wav)", "wav"));
        if (fc.showSaveDialog(frame) == JFileChooser.APPROVE_OPTION) {
            Path raw = fc.getSelectedFile().toPath();
            Path target = raw.toString().toLowerCase().endsWith(".wav") ? raw : Path.of(raw + ".wav");
            statusLabel.setText("正在离线渲染 WAV，请稍候……");
            Thread worker = new Thread(() -> {
                try {
                    model.exportWav(target);
                    SwingUtilities.invokeLater(() -> statusLabel.setText("WAV 导出完成：" + target.toAbsolutePath()));
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> showError("导出 WAV 失败", ex));
                }
            }, "WillowTracker-WavExport");
            worker.setDaemon(true);
            worker.start();
        }
    }

    private void showError(String title, Exception ex) {
        statusLabel.setText(title + "：" + ex.getMessage());
        JOptionPane.showMessageDialog(frame, ex.getMessage(), title, JOptionPane.ERROR_MESSAGE);
    }

    public void showWindow() {
        frame.setVisible(true);
    }

    public static void main(String[] args) {
        Path initial = (args.length > 0 && !args[0].isBlank()) ? Path.of(args[0]) : null;
        SwingUtilities.invokeLater(() -> new WillowTrackerEditorMain(initial).showWindow());
    }
}
