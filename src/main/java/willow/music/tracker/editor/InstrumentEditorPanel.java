package willow.music.tracker.editor;

import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.SynthType;
import willow.music.tracker.core.instrument.Waveform;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;

/**
 * 全中文乐器与合成器设计面板：支持 6-OP PM/FM（含 DAG 调制拓扑可视化）、3-OSC 减法合成与滤波器、
 * 基础振荡器以及内存采样器波形预览与实时试听。
 */
public final class InstrumentEditorPanel extends JPanel {

    private final EditorProjectModel model;
    private final DefaultListModel<String> instListModel = new DefaultListModel<>();
    private final JList<String> instList = new JList<>(instListModel);
    private final List<String> instIds = new ArrayList<>();
    private final JPanel detailContainer = new JPanel(new BorderLayout(8, 8));

    private String selectedInstId;
    private boolean updatingList = false;

    public InstrumentEditorPanel(EditorProjectModel model) {
        super(new BorderLayout(8, 8));
        this.model = model;
        setBackground(EditorTheme.BG_DARKEST);
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        instList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        instList.setFont(EditorTheme.FONT_UI);
        JScrollPane leftScroll = new JScrollPane(instList);
        leftScroll.setPreferredSize(new Dimension(235, 420));
        leftScroll.setBorder(EditorTheme.cardBorder("工程乐器预设库"));

        detailContainer.setBackground(EditorTheme.BG_PANEL);
        detailContainer.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftScroll, detailContainer);
        split.setDividerLocation(240);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);

        instList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingList) {
                int idx = instList.getSelectedIndex();
                if (idx >= 0 && idx < instIds.size()) {
                    selectedInstId = instIds.get(idx);
                    rebuildDetailEditor();
                }
            }
        });

        refreshFromModel();
    }

    public void refreshFromModel() {
        updatingList = true;
        try {
            instListModel.clear();
            instIds.clear();
            for (InstrumentDef inst : model.instruments().values()) {
                instIds.add(inst.id());
                instListModel.addElement(inst.name() + "  [" + synthTypeCn(inst.synthType()) + "]");
            }
            if (!instIds.isEmpty()) {
                int idx = selectedInstId != null ? instIds.indexOf(selectedInstId) : 0;
                if (idx < 0) idx = 0;
                selectedInstId = instIds.get(idx);
                instList.setSelectedIndex(idx);
            }
        } finally {
            updatingList = false;
        }
        rebuildDetailEditor();
    }

    private static String synthTypeCn(SynthType t) {
        return switch (t) {
            case BASIC -> "基础波形";
            case FM -> "6-OP FM";
            case SUBTRACTIVE -> "减法合成";
            case SAMPLER -> "采样/程序化鼓";
            case FC14 -> "Future Composer 1.4";
        };
    }

    private void rebuildDetailEditor() {
        detailContainer.removeAll();
        InstrumentDef inst = selectedInstId != null ? model.instruments().get(selectedInstId) : null;
        if (inst == null) {
            detailContainer.add(new JLabel("请从左侧选择一个乐器预设。"), BorderLayout.CENTER);
            detailContainer.revalidate();
            detailContainer.repaint();
            return;
        }

        // Top header & live audition buttons
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        header.setBackground(EditorTheme.BG_ELEVATED);
        JLabel title = new JLabel(inst.name() + "  (" + inst.id() + " · " + synthTypeCn(inst.synthType()) + ")");
        title.setFont(EditorTheme.FONT_TITLE);
        title.setForeground(EditorTheme.ACCENT_CYAN);
        header.add(title);

        JButton playNoteBtn = EditorTheme.styledButton("试听单音 (D4)", EditorTheme.ACCENT_GREEN);
        JButton playChordBtn = EditorTheme.styledButton("试听四音和弦 (Dm7)", EditorTheme.ACCENT_AMBER);
        playNoteBtn.addActionListener(e -> model.auditionNotes(inst, new int[]{62}, 0.85));
        playChordBtn.addActionListener(e -> model.auditionNotes(inst, new int[]{62, 65, 69, 72}, 1.25));
        header.add(playNoteBtn);
        header.add(playChordBtn);
        detailContainer.add(header, BorderLayout.NORTH);

        JPanel body = switch (inst.synthType()) {
            case FM -> buildFmEditor(inst);
            case SUBTRACTIVE -> buildSubtractiveEditor(inst);
            case SAMPLER -> buildSamplerPreview(inst);
            case FC14 -> {
                JPanel description = new JPanel(new FlowLayout(FlowLayout.LEFT));
                description.add(new JLabel("播放原始 FC14 波形和音色指令。"));
                yield description;
            }
            case BASIC -> buildBasicEditor(inst);
        };
        JScrollPane bodyScroll = new JScrollPane(body);
        bodyScroll.setBorder(null);
        bodyScroll.getVerticalScrollBar().setUnitIncrement(18);
        detailContainer.add(bodyScroll, BorderLayout.CENTER);

        detailContainer.revalidate();
        detailContainer.repaint();
    }

    private JPanel buildFmEditor(InstrumentDef inst) {
        FmPatchDef fm = inst.fmPatch();
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(EditorTheme.BG_PANEL);

        // Top: DAG topology visualizer + Global FM controls (gain, vibrato, breath noise)
        JPanel topRow = new JPanel(new BorderLayout(10, 6));
        topRow.setBackground(EditorTheme.BG_PANEL);

        FmDagCanvas dagCanvas = new FmDagCanvas(fm);
        dagCanvas.setPreferredSize(new Dimension(340, 145));
        dagCanvas.setBorder(EditorTheme.cardBorder("6-OP 调制拓扑 (算法 #" + fm.algorithmHint() + ")"));
        topRow.add(dagCanvas, BorderLayout.WEST);

        JPanel globalPanel = new JPanel();
        globalPanel.setLayout(new BoxLayout(globalPanel, BoxLayout.Y_AXIS));
        globalPanel.setBackground(EditorTheme.BG_PANEL);
        globalPanel.setBorder(EditorTheme.cardBorder("全局音量 / 颤音 Vibrato / 气息噪声"));

        JSlider gainSlider = slider(0, 150, Math.round(inst.gain() * 100));
        JSlider vibRateSlider = slider(0, 120, Math.round(fm.vibrato().rateHz() * 10));
        JSlider vibDepthSlider = slider(0, 50, Math.round(fm.vibrato().depthCents()));
        JSlider vibDelaySlider = slider(0, 600, Math.round(fm.vibrato().delayMs()));
        JSlider breathSlider = slider(0, 100, Math.round(fm.breathNoiseGain() * 1000));

        globalPanel.add(labeledRow("乐器总增益：", gainSlider, "%"));
        globalPanel.add(labeledRow("颤音频率 (0.1 Hz)：", vibRateSlider, "×0.1Hz"));
        globalPanel.add(labeledRow("颤音深度 (音分)：", vibDepthSlider, "cents"));
        globalPanel.add(labeledRow("颤音延迟启动：", vibDelaySlider, "ms"));
        globalPanel.add(labeledRow("气息噪声比例：", breathSlider, "‰"));
        StringBuilder connections = new StringBuilder();
        for (int s=0;s<6;s++) for(int d=0;d<6;d++) if(fm.modDepthRad(s,d)>0) {
            if(!connections.isEmpty()) connections.append(';');
            connections.append(s+1).append('>').append(d+1).append(':').append(fm.modDepthRad(s,d));
        }
        javax.swing.JTextField routing = new javax.swing.JTextField(connections.toString());
        routing.setMaximumSize(new Dimension(Integer.MAX_VALUE,28));
        globalPanel.add(new JLabel("调制连接：源>目标:弧度；例如 2>1:0.48;4>3:0.62"));
        globalPanel.add(routing);
        topRow.add(globalPanel, BorderLayout.CENTER);
        root.add(topRow, BorderLayout.NORTH);

        // Center: 6 Operator editor cards (2x3 grid)
        JPanel opsGrid = new JPanel(new GridLayout(2, 3, 8, 8));
        opsGrid.setBackground(EditorTheme.BG_PANEL);

        JCheckBox[] opEnabled = new JCheckBox[6];
        JSlider[] opRatio = new JSlider[6];
        JSlider[] opLevel = new JSlider[6];
        JSlider[] opAttack = new JSlider[6];
        JSlider[] opDecay = new JSlider[6];
        JSlider[] opRelease = new JSlider[6];
        JSlider[] opFeedback = new JSlider[6];
        JSlider[] opCarrier = new JSlider[6];

        for (int i = 0; i < 6; i++) {
            FmOperatorDef op = fm.operator(i);
            boolean isCarrier = fm.carrierGain(i) > 0.0f;
            JPanel card = new JPanel();
            card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
            card.setBackground(EditorTheme.BG_ELEVATED);
            card.setBorder(EditorTheme.cardBorder("OP" + (i + 1) + (isCarrier ? "（载波 Carrier）" : "（调制器 Mod）")));

            opEnabled[i] = new JCheckBox("启用算子", op.enabled());
            opEnabled[i].setBackground(EditorTheme.BG_ELEVATED);
            opEnabled[i].setForeground(isCarrier ? EditorTheme.ACCENT_CYAN : EditorTheme.ACCENT_AMBER);
            card.add(opEnabled[i]);

            opRatio[i] = slider(5, 160, Math.max(5, Math.min(160, (int) Math.round(op.frequencyRatio() * 10.0))));
            opLevel[i] = slider(0, 150, Math.min(150, Math.round(op.outputLevel() * 100)));
            opAttack[i] = slider(0, 500, Math.min(500, Math.round(op.envelope().timeMs(0))));
            opDecay[i] = slider(10, 1000, Math.min(1000, Math.round(op.envelope().timeMs(1))));
            opRelease[i] = slider(10, 1000, Math.min(1000, Math.round(op.envelope().timeMs(3))));
            opFeedback[i] = slider(0, 200, Math.min(200, Math.round(op.feedbackIndexRad() * 100)));
            opCarrier[i] = slider(0,200,Math.round(fm.carrierGain(i)*100));

            card.add(labeledRow("频率比(×0.1)：", opRatio[i], ""));
            card.add(labeledRow("输出电平(%)：", opLevel[i], "%"));
            card.add(labeledRow("起音 Attack：", opAttack[i], "ms"));
            card.add(labeledRow("衰减 Decay：", opDecay[i], "ms"));
            card.add(labeledRow("释音 Release：", opRelease[i], "ms"));
            card.add(labeledRow("自反馈(×0.01)：", opFeedback[i], "rad"));
            card.add(labeledRow("载波输出(%)：",opCarrier[i],"%"));
            opsGrid.add(card);
        }
        root.add(opsGrid, BorderLayout.CENTER);

        // Apply button bar
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        footer.setBackground(EditorTheme.BG_PANEL);
        JButton applyBtn = EditorTheme.styledButton("应用 FM 音色修改并实时生效", EditorTheme.ACCENT_CYAN);
        applyBtn.addActionListener(e -> {
            try {
            FmPatchDef.Builder fb = FmPatchDef.builder()
                    .algorithmHint(fm.algorithmHint())
                    .vibrato(new LfoParams(
                            vibRateSlider.getValue() / 10.0f,
                            vibDepthSlider.getValue(),
                            vibDelaySlider.getValue(),
                            120.0f))
                    .breathNoiseGain(breathSlider.getValue() / 1000.0f);

            if (fm.feedbackSrcOp() >= 0 && fm.delayedFeedbackRad() > 0.0f) {
                fb.delayedFeedback(fm.feedbackSrcOp(), fm.feedbackDstOp(), fm.delayedFeedbackRad());
            }

            for (int i = 0; i < 6; i++) {
                FmOperatorDef orig = fm.operator(i);
                MultiStageEnvelopeParams oe = orig.envelope();
                float[] ts = {opAttack[i].getValue(), opDecay[i].getValue(), oe.timeMs(2), opRelease[i].getValue()};
                float[] ls = oe.levelsCopy();
                boolean[] exps = {oe.isExponential(0), oe.isExponential(1), oe.isExponential(2), oe.isExponential(3)};
                MultiStageEnvelopeParams newEnv = new MultiStageEnvelopeParams(oe.initialLevel(), ts, ls, exps);

                FmOperatorDef updatedOp = FmOperatorDef.builder()
                        .enabled(opEnabled[i].isSelected())
                        .ratio(opRatio[i].getValue() / 10.0)
                        .detuneCents(orig.detuneCents())
                        .outputLevel(opLevel[i].getValue() / 100.0f)
                        .velocitySensitivity(orig.velocitySensitivity())
                        .keyRateScaling(orig.keyRateScaling())
                        .keyLevelScaling(orig.keyLevelBreakMidi(), orig.keyLevelLeftDbPerOct(), orig.keyLevelRightDbPerOct())
                        .feedbackIndexRad(opFeedback[i].getValue() / 100.0f)
                        .envelope(newEnv)
                        .build();
                fb.operator(i, updatedOp);
                fb.carrier(i, opCarrier[i].getValue()/100f);
            }
            for (String edge : routing.getText().split(";")) {
                if(edge.isBlank())continue;
                String[] pieces=edge.trim().split("[>:]");
                if(pieces.length!=3)throw new IllegalArgumentException("连接格式：2>1:0.48;4>3:0.62");
                fb.connect(Integer.parseInt(pieces[0].trim())-1,Integer.parseInt(pieces[1].trim())-1,Float.parseFloat(pieces[2].trim()));
            }
            InstrumentDef updatedInst = InstrumentDef.builder(inst.id())
                    .name(inst.name())
                    .fmPatch(fb.build())
                    .gain(gainSlider.getValue() / 100.0f)
                    .detuneCents(inst.detuneCents())
                    .octaveShift(inst.octaveShift())
                    .voiceMode(inst.voiceMode())
                    .portamentoMs(inst.portamentoMs())
                    .chokeGroup(inst.chokeGroup())
                    .build();
            model.putInstrument(updatedInst);
            } catch(RuntimeException ex) {
                javax.swing.JOptionPane.showMessageDialog(this,ex.getMessage(),"FM 参数无效",javax.swing.JOptionPane.ERROR_MESSAGE);
            }
        });
        footer.add(applyBtn);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private JPanel buildSubtractiveEditor(InstrumentDef inst) {
        SubtractivePatchDef sub = inst.subtractivePatch();
        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBackground(EditorTheme.BG_PANEL);

        // Oscillators card
        JPanel oscCard = new JPanel(new GridLayout(3, 1, 6, 6));
        oscCard.setBackground(EditorTheme.BG_ELEVATED);
        oscCard.setBorder(EditorTheme.cardBorder("三振荡器混音 (PolyBLEP 抗混叠)"));

        JCheckBox[] oscEn = new JCheckBox[3];
        List<JComboBox<Waveform>> oscWf = new ArrayList<>(3);
        JSlider[] oscGain = new JSlider[3];
        JSlider[] oscDetune = new JSlider[3];

        for (int i = 0; i < 3; i++) {
            SubtractivePatchDef.OscSlot slot = sub.oscillator(i);
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
            row.setBackground(EditorTheme.BG_ELEVATED);
            oscEn[i] = new JCheckBox("OSC " + (i + 1), slot.enabled());
            oscEn[i].setBackground(EditorTheme.BG_ELEVATED);
            JComboBox<Waveform> wfBox = new JComboBox<>(Waveform.values());
            wfBox.setSelectedItem(slot.waveform());
            oscWf.add(wfBox);
            oscGain[i] = slider(0, 120, Math.round(slot.gain() * 100));
            oscGain[i].setPreferredSize(new Dimension(120, 24));
            oscDetune[i] = slider(-50, 50, Math.round(slot.detuneCents()));
            oscDetune[i].setPreferredSize(new Dimension(110, 24));

            row.add(oscEn[i]);
            row.add(new JLabel("波形："));
            row.add(wfBox);
            row.add(new JLabel("音量："));
            row.add(oscGain[i]);
            row.add(new JLabel("失谐(音分)："));
            row.add(oscDetune[i]);
            oscCard.add(row);
        }
        root.add(oscCard);
        root.add(Box.createVerticalStrut(8));

        // Filter & Envelopes card
        FilterDef f = sub.filter();
        AdsrParams amp = sub.ampEnvelope();
        JPanel filterCard = new JPanel(new GridLayout(0, 2, 10, 4));
        filterCard.setBackground(EditorTheme.BG_ELEVATED);
        filterCard.setBorder(EditorTheme.cardBorder("逐 Voice TPT SVF 滤波器与包络"));

        JComboBox<TptSvfFilter.Mode> fMode = new JComboBox<>(TptSvfFilter.Mode.values());
        fMode.setSelectedItem(f.mode());
        JSlider fCutoff = slider(60, 8000, Math.min(8000, Math.max(60, Math.round(f.cutoffHz()))));
        JSlider fRes = slider(5, 85, Math.min(85, Math.max(5, Math.round(f.resonanceQ() * 10))));
        JSlider fEnvOct = slider(-30, 40, Math.round(f.envAmountOctaves() * 10));
        JSlider driveSlider = slider(10, 40, Math.round(sub.drive() * 10));
        JSlider gainSlider = slider(0, 150, Math.round(inst.gain() * 100));

        JSlider ampA = slider(0, 800, Math.min(800, Math.round(amp.attackMs())));
        JSlider ampD = slider(10, 1000, Math.min(1000, Math.round(amp.decayMs())));
        JSlider ampS = slider(0, 100, Math.round(amp.sustainLevel() * 100));
        JSlider ampR = slider(10, 1500, Math.min(1500, Math.round(amp.releaseMs())));

        JPanel modeRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
        modeRow.setBackground(EditorTheme.BG_ELEVATED);
        modeRow.add(new JLabel("滤波类型："));
        modeRow.add(fMode);

        filterCard.add(modeRow);
        filterCard.add(labeledRow("截止频率 Cutoff：", fCutoff, "Hz"));
        filterCard.add(labeledRow("共振 Q (×0.1)：", fRes, ""));
        filterCard.add(labeledRow("滤波包络深度(×0.1八度)：", fEnvOct, "oct"));
        filterCard.add(labeledRow("模拟驱动 Drive(×0.1)：", driveSlider, ""));
        filterCard.add(labeledRow("乐器总增益：", gainSlider, "%"));
        filterCard.add(labeledRow("音量 Attack：", ampA, "ms"));
        filterCard.add(labeledRow("音量 Decay：", ampD, "ms"));
        filterCard.add(labeledRow("音量 Sustain：", ampS, "%"));
        filterCard.add(labeledRow("音量 Release：", ampR, "ms"));
        root.add(filterCard);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        footer.setBackground(EditorTheme.BG_PANEL);
        JButton applyBtn = EditorTheme.styledButton("应用减法音色修改并实时生效", EditorTheme.ACCENT_CYAN);
        applyBtn.addActionListener(e -> {
            SubtractivePatchDef.Builder sb = SubtractivePatchDef.builder()
                    .ampEnvelope(AdsrParams.of(ampA.getValue(), ampD.getValue(), ampS.getValue() / 100.0f, ampR.getValue()))
                    .filter(FilterDef.of(
                            (TptSvfFilter.Mode) fMode.getSelectedItem(),
                            fCutoff.getValue(),
                            fRes.getValue() / 10.0f,
                            f.envelope(),
                            fEnvOct.getValue() / 10.0f,
                            f.keyTracking()))
                    .drive(driveSlider.getValue() / 10.0f)
                    .vibrato(sub.vibrato());
            for (int i = 0; i < 3; i++) {
                if (oscEn[i].isSelected()) {
                    SubtractivePatchDef.OscSlot orig = sub.oscillator(i);
                    sb.osc(i, SubtractivePatchDef.OscSlot.of(
                            (Waveform) oscWf.get(i).getSelectedItem(),
                            oscGain[i].getValue() / 100.0f,
                            orig.pulseDuty(),
                            orig.octaveShift(),
                            oscDetune[i].getValue()));
                }
            }
            InstrumentDef updated = InstrumentDef.builder(inst.id())
                    .name(inst.name())
                    .subtractivePatch(sb.build())
                    .gain(gainSlider.getValue() / 100.0f)
                    .voiceMode(inst.voiceMode())
                    .portamentoMs(inst.portamentoMs())
                    .chokeGroup(inst.chokeGroup())
                    .build();
            model.putInstrument(updated);
        });
        footer.add(applyBtn);
        root.add(footer);
        return root;
    }

    private JPanel buildSamplerPreview(InstrumentDef inst) {
        SampleData sd = inst.samplerPatch().sample();
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBackground(EditorTheme.BG_PANEL);

        JLabel info = new JLabel(String.format(
                "采样缓冲：%s  |  采样率：%d Hz  |  长度：%d 帧 (%.3f 秒)  |  声道：%s  |  Choke 编组：%d",
                sd.id(), sd.sampleRate(), sd.frameCount(), sd.frameCount() / (double) sd.sampleRate(),
                sd.isStereo() ? "立体声" : "单声道", inst.chokeGroup()));
        info.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        p.add(info, BorderLayout.NORTH);

        JPanel waveCanvas = new JPanel() {
            @Override
            protected void paintComponent(Graphics gRaw) {
                super.paintComponent(gRaw);
                Graphics2D g = (Graphics2D) gRaw;
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                int mid = h / 2;
                g.setColor(EditorTheme.BG_DARKEST);
                g.fillRect(0, 0, w, h);
                g.setColor(EditorTheme.GRID_LINE);
                g.drawLine(0, mid, w, mid);
                g.setColor(EditorTheme.ACCENT_GREEN);
                int n = sd.frameCount();
                int step = Math.max(1, n / Math.max(1, w));
                for (int x = 0; x < w; x++) {
                    int idx = Math.min(n - 1, (int) ((x / (double) w) * n));
                    float minV = 0, maxV = 0;
                    for (int k = 0; k < step && idx + k < n; k++) {
                        float v = sd.sampleLeft(idx + k);
                        if (v < minV) minV = v;
                        if (v > maxV) maxV = v;
                    }
                    int y1 = mid - Math.round(maxV * (mid - 12));
                    int y2 = mid - Math.round(minV * (mid - 12));
                    g.drawLine(x, y1, x, y2);
                }
            }
        };
        waveCanvas.setPreferredSize(new Dimension(600, 180));
        waveCanvas.setBorder(EditorTheme.cardBorder("内存波形预览（零磁盘 I/O）"));
        p.add(waveCanvas, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildBasicEditor(InstrumentDef inst) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10));
        p.setBackground(EditorTheme.BG_PANEL);
        p.add(new JLabel("基础波形：" + inst.waveform() + "  |  总增益：" + inst.gain()
                + "  |  ADSR：" + inst.ampEnvelope()));
        return p;
    }

    private static JSlider slider(int min, int max, int val) {
        JSlider s = new JSlider(min, max, Math.max(min, Math.min(max, val)));
        s.setBackground(EditorTheme.BG_ELEVATED);
        return s;
    }

    private static JPanel labeledRow(String labelText, JSlider slider, String unit) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBackground(EditorTheme.BG_ELEVATED);
        JLabel lbl = new JLabel(labelText);
        lbl.setPreferredSize(new Dimension(125, 22));
        JLabel val = new JLabel(slider.getValue() + " " + unit);
        val.setFont(EditorTheme.FONT_MONO.deriveFont(11f));
        val.setPreferredSize(new Dimension(68, 22));
        slider.addChangeListener(e -> val.setText(slider.getValue() + " " + unit));
        row.add(lbl, BorderLayout.WEST);
        row.add(slider, BorderLayout.CENTER);
        row.add(val, BorderLayout.EAST);
        return row;
    }

    /** Visual 6-OP FM DAG routing diagram. */
    private static final class FmDagCanvas extends JPanel {
        private final FmPatchDef patch;

        FmDagCanvas(FmPatchDef patch) {
            this.patch = patch;
            setBackground(EditorTheme.BG_DARKEST);
        }

        @Override
        protected void paintComponent(Graphics gRaw) {
            super.paintComponent(gRaw);
            Graphics2D g = (Graphics2D) gRaw;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Layout 6 ops cleanly: carriers on bottom row, modulators on top row
            int[] xs = new int[6];
            int[] ys = new int[6];
            int topIdx = 0;
            int botIdx = 0;
            for (int i = 0; i < 6; i++) {
                boolean carrier = patch.carrierGain(i) > 0.0f;
                if (carrier) {
                    xs[i] = 44 + botIdx * 62;
                    ys[i] = 102;
                    botIdx++;
                } else {
                    xs[i] = 44 + topIdx * 62;
                    ys[i] = 46;
                    topIdx++;
                }
            }

            // Draw modulation edges
            g.setStroke(new BasicStroke(1.8f));
            for (int src = 0; src < 6; src++) {
                for (int dst = 0; dst < 6; dst++) {
                    float depth = patch.modDepthRad(src, dst);
                    if (depth > 0.0f) {
                        g.setColor(EditorTheme.ACCENT_AMBER);
                        g.drawLine(xs[src], ys[src], xs[dst], ys[dst]);
                    }
                }
            }

            // Draw operator nodes
            for (int i = 0; i < 6; i++) {
                boolean en = patch.operator(i).enabled();
                boolean carrier = patch.carrierGain(i) > 0.0f;
                Color fill = !en ? EditorTheme.BG_GRID_DARK
                        : (carrier ? EditorTheme.ACCENT_CYAN : EditorTheme.ACCENT_AMBER);
                g.setColor(fill);
                g.fillRoundRect(xs[i] - 18, ys[i] - 13, 36, 26, 8, 8);
                g.setColor(Color.WHITE);
                g.drawRoundRect(xs[i] - 18, ys[i] - 13, 36, 26, 8, 8);
                g.setColor(en ? Color.BLACK : EditorTheme.TEXT_SECONDARY);
                g.setFont(EditorTheme.FONT_BOLD.deriveFont(11f));
                g.drawString("OP" + (i + 1), xs[i] - 12, ys[i] + 4);
            }
        }
    }
}
