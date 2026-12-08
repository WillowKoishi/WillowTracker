package willow.music.tracker.editor;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;

/**
 * WillowTracker 90 年代经典风格纯原生中文桌面 Tracker（致敬 FastTracker II / Impulse Tracker / ProTracker）。
 *
 * <p>零 WebUI、零外部第三方依赖、纯 Java 21 原生桌面窗口：
 * <ul>
 *   <li>上半区：乐段序列表 (Order List) + 走带参数 + 双声道实时磷光示波器 + 5-Bus 实时混音台 + 编号乐器槽位</li>
 *   <li>下半区：经典竖向 64 行 × 10 通道居中滚屏 Pattern 步进矩阵（支持 Z-M / Q-U 电脑键盘实时弹奏录入），可一键切换音色合成器与自动化曲线</li>
 *   <li>音频引擎：170 ms 预缓冲防爆音 JavaSound 实时直驱 + 零分配纯 Java 合成器与 5-Bus 隔离 DSP</li>
 * </ul>
 */
public final class WillowTrackerEditorMain {

    private static final String CARD_MATRIX = "MATRIX";
    private static final String CARD_SYNTH = "SYNTH";
    private static final String CARD_AUTO = "AUTO";

    public static void main(String[] args) {
        // Prevent macOS JDK 21 Metal pipeline composite-font glyph eviction (missing CJK/ASCII characters)
        if (System.getProperty("os.name", "").toLowerCase().contains("mac")
                && System.getProperty("sun.java2d.metal") == null) {
            System.setProperty("sun.java2d.metal", "false");
        }
        SwingUtilities.invokeLater(WillowTrackerEditorMain::launchRetroTracker);
    }

    private static void launchRetroTracker() {
        EditorTheme.installLookAndFeel();

        EditorProjectModel model = new EditorProjectModel();
        model.loadVeridisQuoFullArrangement();

        JFrame frame = new JFrame("WillowTracker v1.0 —  (" + model.title() + ")");
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setMinimumSize(new Dimension(1220, 740));
        frame.setSize(1400, 860);
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 4));
        root.setBackground(RetroTrackerStyle.BG_CHASSIS);
        root.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        // Lower deck: CardLayout (Default = Classic Vertical Pattern Matrix!)
        TrackerPatternMatrixPanel matrix = new TrackerPatternMatrixPanel(model);
        InstrumentEditorPanel synthPanel = new InstrumentEditorPanel(model);
        AutomationEditorPanel autoPanel = new AutomationEditorPanel(model);

        CardLayout lowerCards = new CardLayout();
        JPanel lowerDeck = new JPanel(lowerCards);
        lowerDeck.setBackground(RetroTrackerStyle.BG_CRT);
        lowerDeck.add(matrix, CARD_MATRIX);
        lowerDeck.add(synthPanel, CARD_SYNTH);
        lowerDeck.add(autoPanel, CARD_AUTO);

        // Upper deck: Authentic 1990s FT2/IT 3-Column Hardware Console
        TrackerConsolePanel.FileCallbacks fileCb = new TrackerConsolePanel.FileCallbacks() {
            @Override
            public void onLoadVeridisQuo() {
                model.loadVeridisQuoFullArrangement();
                matrix.setCurrentOrder(0, false);
                frame.setTitle("WillowTracker v1.0 — " + model.title());
                matrix.requestFocusInWindow();
            }

            @Override
            public void onLoadOriginal() {
                model.loadOriginalShowcase();
                matrix.setCurrentOrder(0, false);
                frame.setTitle("WillowTracker v1.0 — " + model.title());
                matrix.requestFocusInWindow();
            }

            @Override
            public void onImportMidi() {
                chooseFile(frame, "导入标准 MIDI (.mid)", "标准 MIDI 文件 (*.mid)", "mid", false, p -> {
                    model.importMidiFile(p);
                    matrix.setCurrentOrder(0, false);
                    frame.setTitle("WillowTracker v1.0 — " + model.title());
                });
            }

            @Override
            public void onOpenWtk() {
                chooseFile(frame, "打开 .wtk 工程", "WillowTracker 工程 (*.wtk)", "wtk", false, p -> {
                    model.openWtk(p);
                    matrix.setCurrentOrder(0, false);
                    frame.setTitle("WillowTracker v1.0 — " + model.title());
                });
            }

            @Override
            public void onSaveWtk() {
                chooseFile(frame, "保存压缩工程 (.wtk)", "WillowTracker 工程 (*.wtk)", "wtk", true, p -> {
                    Path out = p.toString().endsWith(".wtk") ? p : Path.of(p + ".wtk");
                    model.saveWtk(out);
                    JOptionPane.showMessageDialog(frame, "已保存工程至：\n" + out);
                });
            }

            @Override
            public void onExportWav() {
                chooseFile(frame, "导出 48 kHz 立体声 WAV", "WAV 音频 (*.wav)", "wav", true, p -> {
                    Path out = p.toString().endsWith(".wav") ? p : Path.of(p + ".wav");
                    model.exportWav(out);
                    JOptionPane.showMessageDialog(frame, "已渲染导出 WAV：\n" + out);
                });
            }
        };

        TrackerConsolePanel console = new TrackerConsolePanel(model, matrix, view -> {
            switch (view) {
                case MATRIX -> { lowerCards.show(lowerDeck, CARD_MATRIX); matrix.requestFocusInWindow(); }
                case SYNTH -> lowerCards.show(lowerDeck, CARD_SYNTH);
                case AUTOMATION -> lowerCards.show(lowerDeck, CARD_AUTO);
            }
        }, fileCb);

        // Bottom retro status bar
        JPanel statusBar = new JPanel(new BorderLayout(10, 0));
        statusBar.setBackground(RetroTrackerStyle.BG_PANEL);
        statusBar.setBorder(BorderFactory.createCompoundBorder(
                RetroTrackerStyle.sunkenBevel(),
                BorderFactory.createEmptyBorder(3, 8, 3, 8)));

        JLabel statusLeft = new JLabel("就绪");
        statusLeft.setFont(RetroTrackerStyle.FONT_MONO_SM);
        statusLeft.setForeground(RetroTrackerStyle.COL_NOTE);

        JLabel statusRight = new JLabel("快捷键: 方向键 | Z-M/Q-U录入 | Del删音 | Cmd/Ctrl+Z撤销 | 空格播/停 | F5整曲 | F6本段 | F8停止");
        statusRight.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        statusRight.setForeground(RetroTrackerStyle.TEXT_DIM);

        statusBar.add(statusLeft, BorderLayout.WEST);
        statusBar.add(statusRight, BorderLayout.EAST);

        matrix.setStatusListener(statusLeft::setText);
        matrix.setSelectionListener(console::refreshLiveVisuals);

        // Global classic Tracker transport key bindings (F5 / F6 / F8 / Space)
        bindGlobalKey(root, KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), "playSong",
                () -> console.playFromTick(0L));
        bindGlobalKey(root, KeyStroke.getKeyStroke(KeyEvent.VK_F6, 0), "playOrder",
                () -> console.playFromTick(matrix.currentOrder() * model.ppq() * 16L));
        bindGlobalKey(root, KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0), "stopSong",
                model::stopPlayback);
        bindGlobalKey(root, KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "togglePlay",
                console::togglePlayPause);

        // Undo / Redo shortcuts (Cmd+Z / Cmd+Shift+Z on macOS, Ctrl+Z / Ctrl+Y / Ctrl+Shift+Z on Win/Linux)
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        bindGlobalKey(root, KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuMask), "undoEdit", () -> {
            if (model.undo()) { console.syncUndoRedoButtons(); matrix.invalidateCache(); }
        });
        bindGlobalKey(root, KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuMask | InputEvent.SHIFT_DOWN_MASK), "redoEditShift", () -> {
            if (model.redo()) { console.syncUndoRedoButtons(); matrix.invalidateCache(); }
        });
        bindGlobalKey(root, KeyStroke.getKeyStroke(KeyEvent.VK_Y, menuMask), "redoEditY", () -> {
            if (model.redo()) { console.syncUndoRedoButtons(); matrix.invalidateCache(); }
        });

        root.add(console, BorderLayout.NORTH);
        root.add(lowerDeck, BorderLayout.CENTER);
        root.add(statusBar, BorderLayout.SOUTH);
        frame.setContentPane(root);

        // 30 fps lightweight visual refresh (animates top CRT + all 10 per-track channel waveforms smoothly!)
        Timer uiTimer = new Timer(33, e -> {
            model.setScopeViewVisible(matrix.isShowing());
            matrix.syncPlayheadFromModel();
            if (model.isPlaybackRunning()) {
                matrix.repaint();
            }
            console.refreshLiveVisuals();
            if (model.playbackError() != null) statusLeft.setText("音频输出异常：" + model.playbackError());
        });
        uiTimer.start();

        frame.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent e) {
                uiTimer.stop();
                model.setScopeViewVisible(false);
                model.setBusScopeViewVisible(false);
            }

            @Override
            public void windowGainedFocus(WindowEvent e) {
                model.setScopeViewVisible(matrix.isShowing());
                model.setBusScopeViewVisible(true);
                uiTimer.start();
            }
        });

        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                uiTimer.stop();
                model.stopPlayback();
            }
        });

        frame.setVisible(true);
        SwingUtilities.invokeLater(matrix::requestFocusInWindow);
    }

    private static void bindGlobalKey(JComponent root, KeyStroke stroke, String name, Runnable action) {
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke, name);
        root.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    @FunctionalInterface
    private interface PathConsumer {
        void accept(Path p) throws Exception;
    }

    private static void chooseFile(
            JFrame frame, String title, String desc, String ext, boolean save, PathConsumer action) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle(title);
        fc.setFileFilter(new FileNameExtensionFilter(desc, ext));
        int res = save ? fc.showSaveDialog(frame) : fc.showOpenDialog(frame);
        if (res == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            try {
                action.accept(fc.getSelectedFile().toPath());
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(frame, "操作失败：" + ex.getMessage(), "错误", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
}
