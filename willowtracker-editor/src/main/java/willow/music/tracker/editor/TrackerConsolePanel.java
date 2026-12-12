package willow.music.tracker.editor;

import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.TrackDef;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Classic 1990s FastTracker II / Impulse Tracker 3-column upper hardware console (全中文):
 * <ul>
 *   <li>Left: Order List (乐段序列表 00..37) + BPM / Oct / Step / Pos + Transport (F5/F6/F8/Space)</li>
 *   <li>Center: Live Dual-Trace CRT Oscilloscope + VU Meters + 5-Bus Interactive Mixer (500ms Smooth Mute)</li>
 *   <li>Right: Numbered Instrument Rack (01..0A) + Lower-Deck View Switcher & Project/File Controls</li>
 * </ul>
 */
public final class TrackerConsolePanel extends JPanel {

    public enum LowerView {
        MATRIX,
        SYNTH,
        AUTOMATION,
        PARAMETERS
    }

    public interface FileCallbacks {
        void onNewProject();
        void onLoadOriginal();
        void onImportMidi();
        void onOpenWtk();
        void onSaveWtk();
        void onExportWav();
    }

    private final EditorProjectModel model;
    private final TrackerPatternMatrixPanel matrix;

    // Left: Order list + numeric counters
    private final DefaultListModel<String> orderListModel = new DefaultListModel<>();
    private final JList<String> orderList = new JList<>(orderListModel);
    private final JLabel bpmValLbl = crtValueLabel("107");
    private final JLabel octValLbl = crtValueLabel("4");
    private final JLabel stepValLbl = crtValueLabel("1");
    private final JLabel posValLbl = crtValueLabel("001/152");
    private final JToggleButton recBtn = RetroTrackerStyle.retroToggle("● 录入模式", RetroTrackerStyle.COL_ACCENT_RED);

    // Center: Live Performance Monitor + Oscilloscope + 5-Bus compact console
    private final PerfMonitorCanvas perfCanvas = new PerfMonitorCanvas();
    private final OscilloscopeCanvas scopeCanvas = new OscilloscopeCanvas();
    private final JSlider leftVolumeSlider = new JSlider(JSlider.VERTICAL, 0, 100, 100);
    private final JSlider rightVolumeSlider = new JSlider(JSlider.VERTICAL, 0, 100, 100);
    private final JSlider masterVolumeSlider = new JSlider(JSlider.VERTICAL, 0, 100, 100);
    private final JPanel busStripPanel = new JPanel(new GridLayout(1, 5, 4, 0));
    private final List<BusScopeButton> busMuteBtns = new ArrayList<>();
    private final List<JSlider> busSliders = new ArrayList<>();

    // Right: Instrument list + view tabs (crisp BMP symbols — zero unsupported color emojis!)
    private final DefaultListModel<String> instListModel = new DefaultListModel<>();
    private final JList<String> instList = new JList<>(instListModel);
    private final JToggleButton viewMatrixBtn = RetroTrackerStyle.retroToggle("■ 步进矩阵", RetroTrackerStyle.COL_NOTE);
    private final JToggleButton viewSynthBtn = RetroTrackerStyle.retroToggle("◆ 音色合成器", RetroTrackerStyle.COL_INST);
    private final JToggleButton viewAutoBtn = RetroTrackerStyle.retroToggle("▲ 自动化曲线", RetroTrackerStyle.COL_VOL);
    private final JToggleButton viewParamsBtn = RetroTrackerStyle.retroToggle("● 通用参数", RetroTrackerStyle.COL_NOTE);
    private final JButton undoBtn = RetroTrackerStyle.retroButton("撤销");
    private final JButton redoBtn = RetroTrackerStyle.retroButton("重做");


    public TrackerConsolePanel(
            EditorProjectModel model,
            TrackerPatternMatrixPanel matrix,
            Consumer<LowerView> onSwitchView,
            FileCallbacks fileCallbacks) {
        super(new GridBagLayout());
        this.model = model;
        this.matrix = matrix;
        setBackground(RetroTrackerStyle.BG_CHASSIS);
        setBorder(BorderFactory.createCompoundBorder(
                RetroTrackerStyle.raisedBevel(),
                BorderFactory.createEmptyBorder(5, 6, 5, 6)));
        setPreferredSize(new Dimension(1280, 218));

        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.BOTH;
        gc.gridy = 0;
        gc.weighty = 1.0;

        gc.gridx = 0;
        gc.weightx = 0.34;
        gc.insets = new Insets(0, 0, 0, 6);
        add(buildLeftOrderAndTransport(), gc);

        gc.gridx = 1;
        gc.weightx = 0.36;
        gc.insets = new Insets(0, 0, 0, 6);
        add(buildCenterScopeAndBuses(), gc);

        gc.gridx = 2;
        gc.weightx = 0.30;
        gc.insets = new Insets(0, 0, 0, 0);
        add(buildRightInstrumentsAndFiles(onSwitchView, fileCallbacks), gc);

        refreshAllFromModel();
        model.addListener(this::refreshAllFromModel);
    }

    private JPanel buildLeftOrderAndTransport() {
        JPanel p = new JPanel(new BorderLayout(5, 4));
        p.setBackground(RetroTrackerStyle.BG_PANEL);
        p.setBorder(BorderFactory.createCompoundBorder(
                RetroTrackerStyle.raisedBevel(),
                BorderFactory.createEmptyBorder(4, 5, 4, 5)));

        // Left sub-pane: Order List (balanced width so both section names & BPM/transport buttons fit with zero clipping)
        JPanel orderPane = new JPanel(new BorderLayout(0, 3));
        orderPane.setBackground(RetroTrackerStyle.BG_PANEL);
        orderPane.setPreferredSize(new Dimension(196, 180));
        JLabel ordTitle = sectionLabel("乐段序列 (单击跳转)");
        orderPane.add(ordTitle, BorderLayout.NORTH);

        orderList.setBackground(RetroTrackerStyle.BG_CRT);
        orderList.setForeground(RetroTrackerStyle.COL_NOTE);
        orderList.setSelectionBackground(RetroTrackerStyle.BG_PLAYHEAD);
        orderList.setSelectionForeground(RetroTrackerStyle.COL_ROW_BAR);
        orderList.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        orderList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        orderList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!javax.swing.SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1) return;
                int idx = orderList.locationToIndex(e.getPoint());
                if (idx < 0 || orderList.getCellBounds(idx, idx) == null
                        || !orderList.getCellBounds(idx, idx).contains(e.getPoint())) return;
                orderList.setSelectedIndex(idx);
                matrix.setCurrentOrder(idx, true);
                matrix.requestFocusInWindow();
            }
        });
        JScrollPane sp = new JScrollPane(orderList,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(RetroTrackerStyle.sunkenBevel());
        orderPane.add(sp, BorderLayout.CENTER);
        p.add(orderPane, BorderLayout.WEST);

        // Right sub-pane: Numeric parameters + transport keys
        JPanel ctrl = new JPanel(new BorderLayout(0, 4));
        ctrl.setBackground(RetroTrackerStyle.BG_PANEL);

        JPanel params = new JPanel(new GridLayout(4, 1, 0, 3));
        params.setBackground(RetroTrackerStyle.BG_PANEL);
        params.add(stepperRow("速度 BPM", bpmValLbl,
                () -> model.setBpm(Math.max(40, model.bpm() - 1)),
                () -> model.setBpm(Math.min(240, model.bpm() + 1))));
        params.add(stepperRow("八度 OCT", octValLbl,
                () -> { matrix.setEditOctave(matrix.editOctave() - 1); syncCounters(); },
                () -> { matrix.setEditOctave(matrix.editOctave() + 1); syncCounters(); }));
        params.add(stepperRow("步进 STP", stepValLbl,
                () -> { matrix.setEditStep(matrix.editStep() - 1); syncCounters(); },
                () -> { matrix.setEditStep(matrix.editStep() + 1); syncCounters(); }));

        JPanel posRow = new JPanel(new BorderLayout(4, 0));
        posRow.setBackground(RetroTrackerStyle.BG_PANEL);
        JLabel posLbl = new JLabel("当前小节");
        posLbl.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        posLbl.setForeground(RetroTrackerStyle.TEXT_DIM);
        posRow.add(posLbl, BorderLayout.WEST);
        posRow.add(posValLbl, BorderLayout.CENTER);
        params.add(posRow);
        ctrl.add(params, BorderLayout.CENTER);

        // Classic FT2 transport buttons
        JPanel trans = new JPanel(new GridLayout(2, 2, 4, 4));
        trans.setBackground(RetroTrackerStyle.BG_PANEL);
        JButton playSongBtn = RetroTrackerStyle.retroButton("▶ 整曲 F5", RetroTrackerStyle.COL_VOL);
        playSongBtn.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        playSongBtn.addActionListener(e -> playFromTick(0L));
        JButton playCurBtn = RetroTrackerStyle.retroButton("▶ 本段 F6", RetroTrackerStyle.COL_NOTE);
        playCurBtn.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        playCurBtn.addActionListener(e -> playFromTick(matrix.currentOrder() * model.ppq() * 16L));
        JButton stopBtn = RetroTrackerStyle.retroButton("⏹ 停止 F8");
        stopBtn.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        stopBtn.addActionListener(e -> { model.stopPlayback(); matrix.requestFocusInWindow(); });
        recBtn.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        recBtn.setSelected(true);
        recBtn.addActionListener(e -> {
            matrix.setEditMode(recBtn.isSelected());
            matrix.requestFocusInWindow();
        });
        trans.add(playSongBtn);
        trans.add(playCurBtn);
        trans.add(stopBtn);
        trans.add(recBtn);
        ctrl.add(trans, BorderLayout.SOUTH);

        p.add(ctrl, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildCenterScopeAndBuses() {
        JPanel p = new JPanel(new BorderLayout(0, 5));
        p.setBackground(RetroTrackerStyle.BG_PANEL);
        p.setBorder(BorderFactory.createCompoundBorder(
                RetroTrackerStyle.raisedBevel(),
                BorderFactory.createEmptyBorder(4, 5, 4, 5)));

        // Top: Split CRT Performance Monitor (left red-box slot) + Stereo Oscilloscope & VU (right)
        JPanel crtDeck = new JPanel(new GridBagLayout());
        crtDeck.setBackground(RetroTrackerStyle.BG_PANEL);

        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.gridy = 0;
        c.weighty = 0.0;

        c.gridx = 0;
        c.weightx = 0.44;
        c.insets = new Insets(0, 0, 2, 5);
        JButton audioSettings = RetroTrackerStyle.retroButton("音频设置 / 性能报告");
        audioSettings.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        audioSettings.addActionListener(e -> AudioSettingsDialog.show(this, model));
        crtDeck.add(audioSettings, c);

        c.gridx = 1;
        c.weightx = 0.56;
        c.insets = new Insets(0, 0, 2, 0);
        crtDeck.add(sectionLabel("立体声示波器 / 输出音量"), c);

        c.gridy = 1;
        c.weighty = 1.0;

        c.gridx = 0;
        c.weightx = 0.44;
        c.insets = new Insets(0, 0, 0, 5);
        perfCanvas.setBorder(RetroTrackerStyle.sunkenBevel());
        perfCanvas.setPreferredSize(new Dimension(210, 90));
        crtDeck.add(perfCanvas, c);

        c.gridx = 1;
        c.weightx = 0.56;
        c.insets = new Insets(0, 0, 0, 0);
        scopeCanvas.setBorder(RetroTrackerStyle.sunkenBevel());
        scopeCanvas.setPreferredSize(new Dimension(250, 90));
        JPanel scopeAndVolume = new JPanel(new BorderLayout(3, 0));
        scopeAndVolume.setBackground(RetroTrackerStyle.BG_PANEL);
        scopeAndVolume.add(scopeCanvas, BorderLayout.CENTER);
        scopeAndVolume.add(buildOutputVolumeControls(), BorderLayout.EAST);
        crtDeck.add(scopeAndVolume, c);

        p.add(crtDeck, BorderLayout.CENTER);

        // Bottom: 5-Bus Interactive Book-of-Truth Mixer Bar
        JPanel busWrap = new JPanel(new BorderLayout(4, 3));
        busWrap.setBackground(RetroTrackerStyle.BG_PANEL);

        JPanel busTop = new JPanel(new BorderLayout(4, 0));
        busTop.setBackground(RetroTrackerStyle.BG_PANEL);
        busTop.add(sectionLabel("5-Bus 实时混音 (左键500ms静音 / 右键独奏)"), BorderLayout.WEST);

        JPanel quickMute = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        quickMute.setBackground(RetroTrackerStyle.BG_PANEL);
        JButton muteAll = RetroTrackerStyle.retroButton("全静音500ms", RetroTrackerStyle.COL_ACCENT_RED);
        muteAll.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        muteAll.addActionListener(e -> { model.setAllBusesMuted(true, 500.0f); syncBusButtons(); });
        JButton unmuteAll = RetroTrackerStyle.retroButton("全恢复", RetroTrackerStyle.COL_VOL);
        unmuteAll.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        unmuteAll.addActionListener(e -> { model.setAllBusesMuted(false, 500.0f); syncBusButtons(); });
        quickMute.add(muteAll);
        quickMute.add(unmuteAll);
        busTop.add(quickMute, BorderLayout.EAST);
        busWrap.add(busTop, BorderLayout.NORTH);

        busStripPanel.setBackground(RetroTrackerStyle.BG_PANEL);
        busWrap.add(busStripPanel, BorderLayout.CENTER);
        p.add(busWrap, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildOutputVolumeControls() {
        JPanel controls = new JPanel(new GridLayout(1, 3, 0, 0));
        controls.setBackground(RetroTrackerStyle.BG_CRT);
        controls.setBorder(RetroTrackerStyle.sunkenBevel());
        controls.setPreferredSize(new Dimension(54, 90));
        controls.add(outputVolumeColumn("L", "左声道", leftVolumeSlider,
                model.leftVolume(), model::setLeftVolume, RetroTrackerStyle.COL_SCOPE_L));
        controls.add(outputVolumeColumn("R", "右声道", rightVolumeSlider,
                model.rightVolume(), model::setRightVolume, RetroTrackerStyle.COL_SCOPE_R));
        controls.add(outputVolumeColumn("总", "总音量", masterVolumeSlider,
                model.masterVolume(), model::setMasterVolume, RetroTrackerStyle.COL_VOL));
        return controls;
    }

    private JPanel outputVolumeColumn(String label, String tooltip, JSlider slider,
                                      float initial, Consumer<Float> setter, Color color) {
        JPanel column = new JPanel(new BorderLayout(0, 0));
        column.setBackground(RetroTrackerStyle.BG_CRT);
        JLabel title = new JLabel(label, SwingConstants.CENTER);
        title.setForeground(color);
        title.setFont(RetroTrackerStyle.FONT_MONO_SM);
        slider.setBackground(RetroTrackerStyle.BG_CRT);
        slider.setForeground(color);
        slider.getAccessibleContext().setAccessibleName(tooltip);
        slider.setValue(Math.round(initial * 100.0f));
        slider.setToolTipText(tooltip + " " + slider.getValue() + "%");
        slider.addChangeListener(e -> {
            int percent = slider.getValue();
            setter.accept(percent / 100.0f);
            slider.setToolTipText(tooltip + " " + percent + "%");
        });
        column.add(title, BorderLayout.NORTH);
        column.add(slider, BorderLayout.CENTER);
        return column;
    }

    private JPanel buildRightInstrumentsAndFiles(Consumer<LowerView> onSwitchView, FileCallbacks cb) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setBackground(RetroTrackerStyle.BG_PANEL);
        p.setBorder(BorderFactory.createCompoundBorder(
                RetroTrackerStyle.raisedBevel(),
                BorderFactory.createEmptyBorder(4, 5, 4, 5)));

        p.add(sectionLabel("乐器槽位 (01..0A · 点击选轨并试音)"), BorderLayout.NORTH);

        instList.setBackground(RetroTrackerStyle.BG_CRT);
        instList.setForeground(RetroTrackerStyle.COL_INST);
        instList.setSelectionBackground(RetroTrackerStyle.BG_PLAYHEAD);
        instList.setSelectionForeground(RetroTrackerStyle.COL_NOTE);
        instList.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        instList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        instList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int idx = instList.getSelectedIndex();
                if (idx >= 0 && idx < model.tracks().size()) {
                    matrix.setCursorChannel(idx);
                    TrackDef tr = model.tracks().get(idx);
                    InstrumentDef inst = model.instruments().get(tr.instrumentId());
                    int pitch = "bass".equals(tr.busName()) ? 38 : ("rhythm".equals(tr.busName()) ? 36 : 62);
                    model.auditionNotes(inst, new int[]{pitch}, 0.35);
                    matrix.requestFocusInWindow();
                }
            }
        });
        JScrollPane sp = new JScrollPane(instList);
        sp.setBorder(RetroTrackerStyle.sunkenBevel());
        p.add(sp, BorderLayout.CENTER);

        // View tabs + Project/File quick buttons
        JPanel bottom = new JPanel(new GridLayout(2, 1, 0, 4));
        bottom.setBackground(RetroTrackerStyle.BG_PANEL);

        JPanel viewRow = new JPanel(new GridLayout(1, 5, 3, 0));
        viewRow.setBackground(RetroTrackerStyle.BG_PANEL);
        viewMatrixBtn.setSelected(true);
        viewMatrixBtn.addActionListener(e -> { selectViewTab(LowerView.MATRIX); onSwitchView.accept(LowerView.MATRIX); });
        viewSynthBtn.addActionListener(e -> { selectViewTab(LowerView.SYNTH); onSwitchView.accept(LowerView.SYNTH); });
        viewAutoBtn.addActionListener(e -> { selectViewTab(LowerView.AUTOMATION); onSwitchView.accept(LowerView.AUTOMATION); });
        viewParamsBtn.addActionListener(e -> { selectViewTab(LowerView.PARAMETERS); onSwitchView.accept(LowerView.PARAMETERS); });
        viewRow.add(viewMatrixBtn);
        viewRow.add(viewSynthBtn);
        viewRow.add(viewAutoBtn);
        viewRow.add(viewParamsBtn);
        JButton selectInstrument = RetroTrackerStyle.retroButton("选择音色");
        selectInstrument.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        selectInstrument.setToolTipText("选择之后录入音符使用的音色");
        selectInstrument.addActionListener(e -> {
            List<InstrumentDef> choices = model.instruments().values().stream()
                    .sorted(java.util.Comparator.comparing(InstrumentDef::name).thenComparing(InstrumentDef::id)).toList();
            String[] labels = new String[choices.size() + 1];
            labels[0] = "使用轨道默认音色";
            for (int i = 0; i < choices.size(); i++) labels[i + 1] = choices.get(i).name() + " [" + choices.get(i).id() + "]";
            Object selected = javax.swing.JOptionPane.showInputDialog(this, "选择录入音符的音色", "音色选择",
                    javax.swing.JOptionPane.PLAIN_MESSAGE, null, labels, labels[0]);
            if (selected != null) {
                int index = java.util.Arrays.asList(labels).indexOf(selected);
                matrix.setSelectedNoteInstrumentId(index <= 0 ? null : choices.get(index - 1).id());
                matrix.requestFocusInWindow();
            }
        });
        viewRow.add(selectInstrument);
        bottom.add(viewRow);

        JPanel fileRow = new JPanel(new GridLayout(1, 8, 2, 0));
        fileRow.setBackground(RetroTrackerStyle.BG_PANEL);

        undoBtn.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        undoBtn.setToolTipText("撤销上一步编辑 (Cmd/Ctrl+Z)");
        undoBtn.addActionListener(e -> { model.undo(); syncUndoRedoButtons(); matrix.requestFocusInWindow(); });

        redoBtn.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        redoBtn.setToolTipText("重做编辑 (Cmd/Ctrl+Shift+Z)");
        redoBtn.addActionListener(e -> { model.redo(); syncUndoRedoButtons(); matrix.requestFocusInWindow(); });

        JButton bNew = RetroTrackerStyle.retroButton("新建");
        bNew.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        bNew.setToolTipText("新建空白工程");
        bNew.addActionListener(e -> cb.onNewProject());

        JButton bOrig = RetroTrackerStyle.retroButton("原创");
        bOrig.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        bOrig.setToolTipText("加载 WillowTracker 原创 5-Bus 示范曲");
        bOrig.addActionListener(e -> cb.onLoadOriginal());

        JButton bMidi = RetroTrackerStyle.retroButton("导MIDI");
        bMidi.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        bMidi.addActionListener(e -> cb.onImportMidi());

        JButton bOpenWtk = RetroTrackerStyle.retroButton("导WTK");
        bOpenWtk.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        bOpenWtk.setToolTipText("打开 WillowTracker 工程 (.wtk) 或导入 Future Composer (.fc14)");
        bOpenWtk.addActionListener(e -> cb.onOpenWtk());

        JButton bWtk = RetroTrackerStyle.retroButton("存WTK");
        bWtk.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        bWtk.addActionListener(e -> cb.onSaveWtk());

        JButton bWav = RetroTrackerStyle.retroButton("出WAV");
        bWav.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        bWav.addActionListener(e -> cb.onExportWav());

        fileRow.add(undoBtn);
        fileRow.add(redoBtn);
        fileRow.add(bNew);
        fileRow.add(bOrig);
        fileRow.add(bMidi);
        fileRow.add(bOpenWtk);
        fileRow.add(bWtk);
        fileRow.add(bWav);
        bottom.add(fileRow);

        p.add(bottom, BorderLayout.SOUTH);
        return p;
    }

    public void selectViewTab(LowerView v) {
        viewMatrixBtn.setSelected(v == LowerView.MATRIX);
        viewSynthBtn.setSelected(v == LowerView.SYNTH);
        viewAutoBtn.setSelected(v == LowerView.AUTOMATION);
        viewParamsBtn.setSelected(v == LowerView.PARAMETERS);
    }

    public void playFromTick(long tick) {
        try {
            model.stopPlayback();
            model.seekToTick(tick);
            model.startPlayback();
            matrix.requestFocusInWindow();
        } catch (Exception ex) {
            javax.swing.JOptionPane.showMessageDialog(this, "实时音频启动失败：" + ex.getMessage());
        }
    }

    public void togglePlayPause() {
        if (model.isPlaybackRunning()) {
            model.pausePlayback();
        } else {
            try {
                model.startPlayback();
            } catch (Exception ex) {
                javax.swing.JOptionPane.showMessageDialog(this, "实时音频启动失败：" + ex.getMessage());
            }
        }
    }

    public void refreshLiveVisuals() {
        perfCanvas.repaint();
        scopeCanvas.repaint();
        for (BusScopeButton button : busMuteBtns) {
            button.refreshWaveform();
        }
        syncCounters();
        int ord = matrix.currentOrder();
        if (ord >= 0 && ord < orderListModel.size() && orderList.getSelectedIndex() != ord) {
            orderList.setSelectedIndex(ord);
            orderList.ensureIndexIsVisible(ord);
        }
        int ch = matrix.cursorChannel();
        if (ch >= 0 && ch < instListModel.size() && instList.getSelectedIndex() != ch) {
            instList.setSelectedIndex(ch);
        }
    }

    private void syncCounters() {
        double curBpm = model.bpm();
        boolean isWhole = Math.abs(curBpm - Math.rint(curBpm)) < 0.01;
        bpmValLbl.setText(isWhole ? String.format("%.0f", curBpm) : String.format("%.1f", curBpm));
        octValLbl.setText(String.valueOf(matrix.editOctave()));
        stepValLbl.setText(String.valueOf(matrix.editStep()));
        long barTicks = Math.max(1L, model.ppq() * 4L);
        int curBar = model.isPlaybackRunning()
                ? (int) (model.currentTick() / barTicks) + 1
                : matrix.currentOrder() * 4 + (matrix.cursorRow() / 16) + 1;
        int totBars = Math.max(1, (int) (model.lengthTicks() / barTicks));
        posValLbl.setText(String.format("%03d/%03d", Math.min(curBar, totBars), totBars));
        recBtn.setSelected(matrix.isEditMode());
        syncUndoRedoButtons();
    }

    public void syncUndoRedoButtons() {
        undoBtn.setEnabled(model.canUndo());
        redoBtn.setEnabled(model.canRedo());
        undoBtn.setForeground(model.canUndo() ? RetroTrackerStyle.COL_NOTE : RetroTrackerStyle.TEXT_EMPTY);
        redoBtn.setForeground(model.canRedo() ? RetroTrackerStyle.COL_INST : RetroTrackerStyle.TEXT_EMPTY);
    }

    private void refreshAllFromModel() {
        orderListModel.clear();
        int totalOrd = matrix.totalOrders();
        boolean isVq = model.title().contains("Veridis Quo") && totalOrd >= 38;
        for (int o = 0; o < totalOrd; o++) {
            int b1 = o * 4 + 1;
            int b2 = o * 4 + 4;
            String tag = isVq ? vqSectionLabel(o * 4) : ("乐段 " + (o + 1));
            orderListModel.addElement(String.format("%02X [%03d-%03d] %s", o, b1, b2, tag));
        }
        if (orderListModel.size() > 0) {
            orderList.setSelectedIndex(Math.min(matrix.currentOrder(), orderListModel.size() - 1));
        }

        instListModel.clear();
        List<TrackDef> tracks = model.tracks();
        for (int i = 0; i < tracks.size(); i++) {
            TrackDef tr = tracks.get(i);
            InstrumentDef inst = model.instruments().get(tr.instrumentId());
            instListModel.addElement(String.format("%02X %s", i + 1, inst != null ? inst.name() : tr.name()));
        }
        if (instListModel.size() > 0) {
            instList.setSelectedIndex(Math.min(matrix.cursorChannel(), instListModel.size() - 1));
        }

        rebuildBusControls();
        syncCounters();
    }

    private void rebuildBusControls() {
        busStripPanel.removeAll();
        busMuteBtns.clear();
        busSliders.clear();
        List<BusDef> buses = model.buses();
        busStripPanel.setLayout(new GridLayout(1, Math.max(1, buses.size()), 4, 0));

        for (int i = 0; i < buses.size(); i++) {
            final int idx = i;
            BusDef b = buses.get(i);
            Color col = RetroTrackerStyle.busColor(b.name());

            JPanel cell = new JPanel(new BorderLayout(0, 2));
            cell.setBackground(Color.BLACK);
            cell.setBorder(RetroTrackerStyle.sunkenBevel());

            BusScopeButton btn = new BusScopeButton(idx,
                    (i + 1) + " " + RetroTrackerStyle.busNameZh(b.name()), col);
            btn.setFont(RetroTrackerStyle.FONT_UI_SMALL);
            btn.setSelected(!model.isBusMuted(i));
            btn.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON3) {
                        model.setBusSoloed(idx, !model.isBusSoloed(idx), 500.0f);
                        syncBusButtons();
                    }
                }
            });
            btn.addActionListener(e -> {
                model.setBusMuted(idx, !btn.isSelected(), 500.0f);
                syncBusButtons();
                matrix.repaint();
            });

            JSlider sl = new JSlider(0, 150, Math.round(model.busFaderGain(i) * 100));
            sl.setBackground(Color.BLACK);
            sl.setPreferredSize(new Dimension(60, 18));
            sl.addChangeListener(e -> model.setBusFaderGain(idx, sl.getValue() / 100.0f, 25.0f));

            busMuteBtns.add(btn);
            busSliders.add(sl);
            cell.add(btn, BorderLayout.CENTER);
            cell.add(sl, BorderLayout.SOUTH);
            busStripPanel.add(cell);
        }
        busStripPanel.revalidate();
        busStripPanel.repaint();
    }

    public void syncBusButtons() {
        for (int i = 0; i < busMuteBtns.size(); i++) {
            boolean active = !model.isBusMuted(i);
            BusScopeButton btn = busMuteBtns.get(i);
            if (btn.isSelected() != active) {
                btn.setSelected(active);
            }
            BusDef b = model.buses().get(i);
            String soloMark = model.isBusSoloed(i) ? "[S]" : "";
            btn.setText((i + 1) + " " + RetroTrackerStyle.busNameZh(b.name()) + soloMark);
        }
        matrix.repaint();
    }

    private final class BusScopeButton extends JToggleButton {
        private final int busIndex;
        private final Color traceColor;
        private final float[] waveform = new float[128];

        BusScopeButton(int busIndex, String label, Color traceColor) {
            super(label);
            this.busIndex = busIndex;
            this.traceColor = traceColor;
            setForeground(Color.WHITE);
            setBackground(Color.BLACK);
            setOpaque(false);
            setContentAreaFilled(false);
            setFocusPainted(false);
            setHorizontalAlignment(SwingConstants.CENTER);
            setVerticalAlignment(SwingConstants.TOP);
            setBorder(BorderFactory.createCompoundBorder(
                    RetroTrackerStyle.sunkenBevel(),
                    BorderFactory.createEmptyBorder(3, 2, 0, 2)));
        }

        void refreshWaveform() {
            TrackerConsolePanel.this.model.copyBusWaveformSnapshot(busIndex, waveform);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, getWidth(), getHeight());

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(traceColor.getRed(), traceColor.getGreen(), traceColor.getBlue(),
                    isSelected() ? 150 : 70));
            float peak = 0.0f;
            for (float sample : waveform) peak = Math.max(peak, Math.abs(sample));
            float scale = (getHeight() * 0.27f) / Math.max(0.12f, peak);
            int mid = Math.round(getHeight() * 0.68f);
            int lastX = 0;
            int lastY = mid - Math.round(waveform[0] * scale);
            for (int x = 1; x < getWidth(); x++) {
                int sampleIndex = x * (waveform.length - 1) / Math.max(1, getWidth() - 1);
                int y = mid - Math.round(waveform[sampleIndex] * scale);
                g2.drawLine(lastX, lastY, x, y);
                lastX = x;
                lastY = y;
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private JPanel stepperRow(String label, JLabel valueLbl, Runnable onDec, Runnable onInc) {
        JPanel row = new JPanel(new BorderLayout(3, 0));
        row.setBackground(RetroTrackerStyle.BG_PANEL);
        JLabel l = new JLabel(label);
        l.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        l.setForeground(RetroTrackerStyle.TEXT_DIM);
        l.setPreferredSize(new Dimension(56, 20));

        JButton dec = RetroTrackerStyle.retroButton("-");
        dec.setFont(RetroTrackerStyle.FONT_MONO_SM);
        dec.setPreferredSize(new Dimension(24, 20));
        dec.addActionListener(e -> { onDec.run(); matrix.requestFocusInWindow(); });

        JButton inc = RetroTrackerStyle.retroButton("+");
        inc.setFont(RetroTrackerStyle.FONT_MONO_SM);
        inc.setPreferredSize(new Dimension(24, 20));
        inc.addActionListener(e -> { onInc.run(); matrix.requestFocusInWindow(); });

        JPanel btns = new JPanel(new GridLayout(1, 2, 2, 0));
        btns.setBackground(RetroTrackerStyle.BG_PANEL);
        btns.add(dec);
        btns.add(inc);

        row.add(l, BorderLayout.WEST);
        row.add(valueLbl, BorderLayout.CENTER);
        row.add(btns, BorderLayout.EAST);
        return row;
    }

    private static JLabel sectionLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(RetroTrackerStyle.FONT_UI_BOLD);
        l.setForeground(RetroTrackerStyle.COL_ROW_BAR);
        return l;
    }

    private static JLabel crtValueLabel(String text) {
        JLabel l = new JLabel(text, SwingConstants.CENTER);
        l.setOpaque(true);
        l.setBackground(RetroTrackerStyle.BG_CRT);
        l.setForeground(RetroTrackerStyle.COL_NOTE);
        l.setFont(RetroTrackerStyle.FONT_MONO);
        l.setBorder(RetroTrackerStyle.sunkenBevel());
        return l;
    }

    private static String vqSectionLabel(int bar) {
        if (bar < 8) return "前奏A · 长笛风琴";
        if (bar < 16) return "前奏B · 巴洛克重奏";
        if (bar < 24) return "律动渐入 · 贝斯底鼓";
        if (bar < 48) return "核心律动 · 4x4舞曲";
        if (bar < 56) return "Juno-60 琶音切入";
        if (bar < 80) return "Prophet 相位铺底";
        if (bar < 88) return "深层律动 · 贝斯琶音";
        if (bar < 112) return "高潮I · 反拍开镲";
        if (bar < 120) return "空灵滤波间奏";
        if (bar < 144) return "高潮II · 全编回归";
        return "渐弱尾声";
    }

    /**
     * Retro 1990s CRT real-time performance telemetry monitor (DSP CPU load, scrolling sparkline,
     * render block latency vs budget, polyphony, underruns, JVM heap, and audio-thread 0B alloc check).
     */
    private final class PerfMonitorCanvas extends JPanel {
        private final float[] cpuHist = new float[64];

        PerfMonitorCanvas() {
            setBackground(RetroTrackerStyle.BG_CRT);
            setToolTipText("R=PCM Ring 断粮；S=意外 JavaSound STOP；D=DSP 调用超期。详细分位数和延迟见音频设置/性能报告。");
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            g2.setColor(RetroTrackerStyle.BG_CRT);
            g2.fillRect(0, 0, w, h);

            EditorProjectModel.PerfSnapshot pf = model.perfSnapshot();
            model.copyCpuHistorySnapshot(cpuHist);

            Color loadCol = pf.dspCpuPct() >= 75.0f
                    ? RetroTrackerStyle.COL_ACCENT_RED
                    : (pf.dspCpuPct() >= 40.0f ? RetroTrackerStyle.COL_INST : RetroTrackerStyle.COL_SCOPE_L);

            // Row 1: DSP Load % + Peak % + Live Status LED (FontMetrics right-aligned to guarantee zero overlap)
            g2.setFont(RetroTrackerStyle.FONT_MONO_SM);
            java.awt.FontMetrics fm = g2.getFontMetrics();
            g2.setColor(pf.running() ? RetroTrackerStyle.COL_SCOPE_L : RetroTrackerStyle.TEXT_DIM);
            g2.fillOval(7, 6, 6, 6);
            g2.setColor(loadCol);
            g2.drawString(String.format("DSP %4.1f%%", pf.dspCpuPct()), 17, 14);
            String peakTxt = String.format("衰峰%4.1f%%", pf.dspCpuPeakPct());
            g2.setColor(RetroTrackerStyle.TEXT_DIM);
            g2.drawString(peakTxt, Math.max(92, w - 6 - fm.stringWidth(peakTxt)), 14);

            // Row 2: Mini scrolling Synthwave CRT DSP-Load Sparkline (middle area)
            int gx = 6;
            int gy = 18;
            int gw = Math.max(40, w - 12);
            int gh = Math.max(20, h - 54);
            g2.setColor(new Color(14, 6, 30));
            g2.fillRect(gx, gy, gw, gh);
            g2.setColor(RetroTrackerStyle.GRID_LINE);
            g2.drawRect(gx, gy, gw, gh);
            int midY = gy + gh / 2;
            g2.drawLine(gx + 1, midY, gx + gw - 1, midY);

            // Auto-scale cleanly: 0..25% normally (so low 2-10% DSP load is clearly visible), expands to 100% if needed
            float maxScale = 25.0f;
            for (float v : cpuHist) {
                if (v > maxScale) maxScale = Math.min(100.0f, Math.max(50.0f, v * 1.2f));
            }
            int prevX = gx + 1;
            int prevY = gy + gh - 2 - Math.round(Math.min(1.0f, cpuHist[0] / maxScale) * (gh - 4));
            for (int i = 1; i < cpuHist.length; i++) {
                int x = gx + 1 + (i * (gw - 2)) / (cpuHist.length - 1);
                int y = gy + gh - 2 - Math.round(Math.min(1.0f, cpuHist[i] / maxScale) * (gh - 4));
                g2.setColor(new Color(loadCol.getRed(), loadCol.getGreen(), loadCol.getBlue(), 52));
                g2.drawLine(x, y, x, gy + gh - 1);
                g2.setStroke(new BasicStroke(2.6f));
                g2.setColor(new Color(loadCol.getRed(), loadCol.getGreen(), loadCol.getBlue(), 85));
                g2.drawLine(prevX, prevY, x, y);
                g2.setStroke(new BasicStroke(1.3f));
                g2.setColor(loadCol);
                g2.drawLine(prevX, prevY, x, y);
                prevX = x;
                prevY = y;
            }
            String scaleTxt = String.format("%.0f%%", maxScale);
            g2.setColor(RetroTrackerStyle.TEXT_DIM);
            g2.drawString(scaleTxt, gx + gw - 3 - fm.stringWidth(scaleTxt), gy + 11);

            // Row 3 & 4: Honest telemetry (render latency, real hardware underruns vs deadline misses, voices, heap/alloc)
            int yRow3 = h - 21;
            int yRow4 = h - 7;
            g2.setColor(RetroTrackerStyle.COL_SCOPE_R);
            g2.drawString(String.format("块 %.1f/%.0fms", pf.renderMs(), pf.budgetMs()), 6, yRow3);
            String errTxt = String.format("R%d S%d D%d", model.ringUnderflows(), pf.hardwareUnderrunCount(), pf.renderDeadlineMissCount());
            g2.setColor((pf.hardwareUnderrunCount() > 0 || pf.renderDeadlineMissCount() > 0)
                    ? RetroTrackerStyle.COL_ACCENT_RED : RetroTrackerStyle.COL_ROW_BAR);
            g2.drawString(errTxt, Math.max(96, w - 6 - fm.stringWidth(errTxt)), yRow3);

            g2.setColor(RetroTrackerStyle.COL_INST);
            g2.drawString(String.format("复音 %02d/%02d", pf.activeVoices(), pf.maxVoices()), 6, yRow4);
            g2.setColor(RetroTrackerStyle.TEXT_BRIGHT);
            String memAlloc = pf.running()
                    ? String.format("堆%dM 分配%dB", pf.heapUsedMb(), pf.lastAudioAllocBytes())
                    : String.format("堆%dM 待机", pf.heapUsedMb());
            g2.drawString(memAlloc, Math.max(82, w - 6 - fm.stringWidth(memAlloc)), yRow4);

            g2.dispose();
        }
    }

    /**
     * Retro dual-trace green/cyan CRT stereo oscilloscope + L/R segmented VU meters.
     */
    private final class OscilloscopeCanvas extends JPanel {
        private final float[] scopeL = new float[256];
        private final float[] scopeR = new float[256];

        OscilloscopeCanvas() {
            setBackground(RetroTrackerStyle.BG_CRT);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            g2.setColor(RetroTrackerStyle.BG_CRT);
            g2.fillRect(0, 0, w, h);

            int vuW = 36;
            int scopeW = Math.max(40, w - vuW - 8);
            int halfH = h / 2;

            // Subtle Synthwave violet CRT graticule
            g2.setColor(new Color(34, 16, 62));
            g2.drawLine(4, halfH / 2, scopeW, halfH / 2);
            g2.drawLine(4, halfH + halfH / 2, scopeW, halfH + halfH / 2);
            for (int gx = 4; gx < scopeW; gx += 32) {
                g2.drawLine(gx, 2, gx, h - 2);
            }
            g2.setColor(RetroTrackerStyle.GRID_GLOW);
            g2.drawLine(4, halfH, scopeW, halfH);

            model.copyOscilloscopeSnapshot(scopeL, scopeR);

            // L waveform (laser cyan neon glow) & R waveform (hot synthwave magenta neon glow)
            drawTrace(g2, scopeL, 4, scopeW - 6, halfH / 2, halfH * 0.42f, RetroTrackerStyle.COL_SCOPE_L);
            drawTrace(g2, scopeR, 4, scopeW - 6, halfH + halfH / 2, halfH * 0.42f, RetroTrackerStyle.COL_SCOPE_R);

            // Channel & Buffer Health HUD text
            g2.setFont(RetroTrackerStyle.FONT_MONO_SM);
            java.awt.FontMetrics fm = g2.getFontMetrics();
            g2.setColor(RetroTrackerStyle.COL_SCOPE_L);
            g2.drawString("L", 8, 14);
            g2.setColor(RetroTrackerStyle.COL_SCOPE_R);
            g2.drawString("R", 8, halfH + 14);
            EditorProjectModel.PerfSnapshot pf = model.perfSnapshot();
            String bufTxt = pf.running()
                    ? String.format("缓冲 %.0f%% (低%.0f%%)", pf.bufferFillPct(), pf.minBufferFillPct())
                    : String.format("缓冲 %.0fms", pf.bufferCapacityMs());
            g2.setColor(RetroTrackerStyle.COL_ROW_BAR);
            g2.drawString(bufTxt, Math.max(24, scopeW - 6 - fm.stringWidth(bufTxt)), 14);

            // Right side: segmented LED L/R VU bars
            int vx = scopeW + 6;
            drawVuColumn(g2, vx, 6, 12, h - 12, model.masterPeakL());
            drawVuColumn(g2, vx + 16, 6, 12, h - 12, model.masterPeakR());

            g2.dispose();
        }

        private void drawTrace(Graphics2D g2, float[] buf, int x0, int width, int cy, float amp, Color col) {
            int n = buf.length;
            Color glow = new Color(col.getRed(), col.getGreen(), col.getBlue(), 70);
            for (int pass = 0; pass < 2; pass++) {
                g2.setStroke(new BasicStroke(pass == 0 ? 3.2f : 1.4f));
                g2.setColor(pass == 0 ? glow : col);
                int prevX = x0;
                int prevY = cy - Math.round(Math.max(-1.0f, Math.min(1.0f, buf[0])) * amp);
                for (int i = 1; i < n; i++) {
                    int x = x0 + (i * width) / (n - 1);
                    int y = cy - Math.round(Math.max(-1.0f, Math.min(1.0f, buf[i])) * amp);
                    g2.drawLine(prevX, prevY, x, y);
                    prevX = x;
                    prevY = y;
                }
            }
        }

        private void drawVuColumn(Graphics2D g2, int x, int y, int w, int h, float level) {
            int segs = 14;
            int lit = Math.round(Math.min(1.0f, level * 1.15f) * segs);
            int segH = Math.max(2, (h - segs) / segs);
            for (int s = 0; s < segs; s++) {
                int sy = y + h - (s + 1) * (segH + 1);
                boolean on = s < lit;
                if (s >= segs - 2) {
                    g2.setColor(on ? RetroTrackerStyle.COL_ACCENT_RED : new Color(48, 18, 22));
                } else if (s >= segs - 5) {
                    g2.setColor(on ? RetroTrackerStyle.COL_INST : new Color(48, 38, 16));
                } else {
                    g2.setColor(on ? RetroTrackerStyle.COL_VOL : new Color(16, 42, 28));
                }
                g2.fillRect(x, sy, w, segH);
            }
        }
    }
}
