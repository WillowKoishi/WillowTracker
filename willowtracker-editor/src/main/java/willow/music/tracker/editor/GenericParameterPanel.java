package willow.music.tracker.editor;

import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterSpec;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.Locale;

/**
 * Metadata-driven generic parameter editing panel (M3 §5.4 + M5 §7.1).
 *
 * <p>Generates sliders, formatted readouts with units, and reset controls directly from
 * {@link ParameterSpec} and {@link ParameterRegistry}. Real-time smoothed parameters
 * ({@code track.gain}, {@code track.pan}, {@code filter.cutoff}, {@code bus.width}, {@code effect.wet})
 * update live over SPSC without reopening or restarting the audio output device.
 */
public final class GenericParameterPanel extends JPanel {

    private final EditorProjectModel model;
    private final JComboBox<String> trackSelector = new JComboBox<>();
    private final JComboBox<String> busSelector = new JComboBox<>();
    private final JPanel controlsContainer = new JPanel();
    private boolean updatingUi;

    public GenericParameterPanel(EditorProjectModel model) {
        super(new BorderLayout(8, 8));
        this.model = model;
        setBackground(RetroTrackerStyle.BG_CRT);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        topBar.setBackground(RetroTrackerStyle.BG_PANEL);
        topBar.setBorder(RetroTrackerStyle.raisedBevel());

        JLabel trkLbl = new JLabel("轨道:");
        trkLbl.setForeground(RetroTrackerStyle.COL_NOTE);
        trkLbl.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        topBar.add(trkLbl);
        topBar.add(trackSelector);

        JLabel busLbl = new JLabel("总线:");
        busLbl.setForeground(RetroTrackerStyle.COL_INST);
        busLbl.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        topBar.add(busLbl);
        topBar.add(busSelector);

        JLabel hint = new JLabel("实时热更新参数不重启音频设备（按住拖动实时生效，松开写入工程）");
        hint.setForeground(RetroTrackerStyle.TEXT_DIM);
        hint.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        topBar.add(hint);

        add(topBar, BorderLayout.NORTH);

        controlsContainer.setLayout(new BoxLayout(controlsContainer, BoxLayout.Y_AXIS));
        controlsContainer.setBackground(RetroTrackerStyle.BG_CRT);
        JScrollPane scroll = new JScrollPane(controlsContainer);
        scroll.setBorder(RetroTrackerStyle.sunkenBevel());
        scroll.getViewport().setBackground(RetroTrackerStyle.BG_CRT);
        add(scroll, BorderLayout.CENTER);

        trackSelector.addActionListener(e -> { if (!updatingUi) rebuildControls(); });
        busSelector.addActionListener(e -> { if (!updatingUi) rebuildControls(); });

        model.addListener(this::syncSelectorsAndRebuild);
        syncSelectorsAndRebuild();
    }

    private void syncSelectorsAndRebuild() {
        updatingUi = true;
        try {
            int prevTrack = Math.max(0, trackSelector.getSelectedIndex());
            int prevBus = Math.max(0, busSelector.getSelectedIndex());
            trackSelector.removeAllItems();
            for (TrackDef t : model.tracks()) {
                trackSelector.addItem(String.format("%02d: %s [%s]", t.index() + 1, t.name(), t.id()));
            }
            if (trackSelector.getItemCount() > 0) {
                trackSelector.setSelectedIndex(Math.min(prevTrack, trackSelector.getItemCount() - 1));
            }
            busSelector.removeAllItems();
            for (BusDef b : model.buses()) {
                busSelector.addItem(String.format("%02d: %s [%s]", b.index() + 1, b.name(), b.id()));
            }
            if (busSelector.getItemCount() > 0) {
                busSelector.setSelectedIndex(Math.min(prevBus, busSelector.getItemCount() - 1));
            }
        } finally {
            updatingUi = false;
        }
        rebuildControls();
    }

    private void rebuildControls() {
        controlsContainer.removeAll();
        int trackIdx = trackSelector.getSelectedIndex();
        int busIdx = busSelector.getSelectedIndex();

        if (trackIdx >= 0 && trackIdx < model.tracks().size()) {
            TrackDef track = model.tracks().get(trackIdx);
            JPanel trackSection = createSection("轨道实时参数 — " + track.name() + " (" + track.id() + ")");
            addSliderRow(trackSection, ParameterRegistry.require(ParameterRegistry.TRACK_GAIN), track.gain(),
                    (val, commit) -> model.setTrackGainLive(trackIdx, (float) val, commit));
            addSliderRow(trackSection, ParameterRegistry.require(ParameterRegistry.TRACK_PAN), track.pan(),
                    (val, commit) -> model.setTrackPanLive(trackIdx, (float) val, commit));
            addSliderRow(trackSection, ParameterRegistry.require(ParameterRegistry.TRACK_FILTER_CUTOFF), 2000.0,
                    (val, commit) -> model.setTrackCutoffPreview(trackIdx, (float) val));
            JButton clearCutoff = RetroTrackerStyle.retroButton("取消 Cutoff 预览");
            clearCutoff.addActionListener(e -> model.clearTrackCutoffPreview(trackIdx));
            JPanel clearRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
            clearRow.setBackground(RetroTrackerStyle.BG_PANEL);
            clearRow.add(clearCutoff);
            trackSection.add(clearRow);
            controlsContainer.add(trackSection);
        }

        if (busIdx >= 0 && busIdx < model.buses().size()) {
            BusDef bus = model.buses().get(busIdx);
            JPanel busSection = createSection("总线与效果器实时参数 — " + bus.name() + " (" + bus.id() + ")");
            addSliderRow(busSection, ParameterRegistry.require(ParameterRegistry.BUS_WIDTH), 1.0,
                    (val, commit) -> model.setBusWidthLive(busIdx, (float) val));

            List<EffectSpec> fxList = bus.effectSpecs();
            for (int e = 0; e < fxList.size(); e++) {
                EffectSpec fx = fxList.get(e);
                if (fx.kind().supportsWetModulation()) {
                    final int fxIdx = e;
                    double curWet = fx.parameter(fx.kind().wetParameterIndex());
                    String label = String.format("%s [%s] 干湿比", fx.kind().name(),
                            fx.id().isEmpty() ? ("fx_" + e) : fx.id());
                    ParameterSpec base = ParameterRegistry.require(ParameterRegistry.EFFECT_WET);
                    ParameterSpec labeled = new ParameterSpec(
                            base.id(), label, base.unit(), base.scope(),
                            base.min(), base.max(), base.defaultValue(), base.step(),
                            base.displayScale(), base.automatable(), base.smoothingMs(), base.updatePolicy(), base.enumLabels());
                    addSliderRow(busSection, labeled, curWet,
                            (val, commit) -> model.setEffectWetLive(busIdx, fxIdx, (float) val, commit));
                }
            }
            controlsContainer.add(busSection);
        }

        controlsContainer.revalidate();
        controlsContainer.repaint();
    }

    private JPanel createSection(String title) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(RetroTrackerStyle.BG_PANEL);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(4, 4, 8, 4),
                BorderFactory.createTitledBorder(RetroTrackerStyle.raisedBevel(), title)));
        return panel;
    }

    @FunctionalInterface
    private interface ParamValueCallback {
        void onValue(double physicalValue, boolean commit);
    }

    private void addSliderRow(JPanel section, ParameterSpec spec, double initialValue, ParamValueCallback callback) {
        JPanel row = new JPanel(new GridBagLayout());
        row.setBackground(RetroTrackerStyle.BG_PANEL);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));

        JLabel nameLbl = new JLabel(spec.displayNameKey() + " (" + spec.id() + ")");
        nameLbl.setForeground(RetroTrackerStyle.COL_NOTE);
        nameLbl.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        nameLbl.setPreferredSize(new Dimension(240, 24));

        int initPos = (int) Math.round(spec.toNormalized(initialValue) * 1000.0);
        JSlider slider = new JSlider(0, 1000, Math.max(0, Math.min(1000, initPos)));
        slider.setBackground(RetroTrackerStyle.BG_PANEL);

        JLabel valLbl = new JLabel(formatValue(spec, initialValue));
        valLbl.setForeground(RetroTrackerStyle.COL_VOL);
        valLbl.setFont(RetroTrackerStyle.FONT_MONO_SM);
        valLbl.setPreferredSize(new Dimension(110, 24));

        slider.addChangeListener(e -> {
            double val = spec.fromNormalized(slider.getValue() / 1000.0);
            valLbl.setText(formatValue(spec, val));
            boolean commit = !slider.getValueIsAdjusting();
            callback.onValue(val, commit);
        });

        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(2, 6, 2, 6);
        gc.gridy = 0;
        gc.gridx = 0; gc.weightx = 0; gc.fill = GridBagConstraints.NONE;
        row.add(nameLbl, gc);
        gc.gridx = 1; gc.weightx = 1.0; gc.fill = GridBagConstraints.HORIZONTAL;
        row.add(slider, gc);
        gc.gridx = 2; gc.weightx = 0; gc.fill = GridBagConstraints.NONE;
        row.add(valLbl, gc);

        section.add(row);
    }

    private static String formatValue(ParameterSpec spec, double val) {
        String unit = spec.unit().isEmpty() ? "" : (" " + spec.unit());
        if (spec.displayScale() == ParameterSpec.ScaleType.LOGARITHMIC && spec.max() >= 1000.0) {
            return String.format(Locale.ROOT, "%.1f%s", val, unit);
        }
        return String.format(Locale.ROOT, "%.3f%s", val, unit);
    }
}
