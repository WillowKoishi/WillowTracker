package willow.music.tracker.editor;

import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * Visual multi-track Arrangement Timeline showing referenced Pattern blocks across bars.
 * Click the top bar ruler to seek live playback; click blocks to select or add/remove placements.
 */
public final class ArrangementPanel extends JPanel {

    private final EditorProjectModel model;
    private final TimelineCanvas canvas = new TimelineCanvas();

    private final JComboBox<String> trackCombo = new JComboBox<>();
    private final JComboBox<String> patternCombo = new JComboBox<>();
    private final JSpinner startBarSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 512, 1));
    private final JSpinner repeatSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 128, 1));

    private int selectedEntryIndex = -1;

    public ArrangementPanel(EditorProjectModel model) {
        super(new BorderLayout(6, 6));
        this.model = model;
        setBackground(EditorTheme.BG_DARKEST);
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        controls.setBackground(EditorTheme.BG_PANEL);
        controls.add(new JLabel("音轨："));
        controls.add(trackCombo);
        controls.add(new JLabel("Pattern："));
        controls.add(patternCombo);
        controls.add(new JLabel("起始小节："));
        controls.add(startBarSpinner);
        controls.add(new JLabel("重复次数："));
        controls.add(repeatSpinner);

        JButton placeBtn = EditorTheme.styledButton("+ 放置片段", EditorTheme.ACCENT_CYAN);
        JButton deleteBtn = EditorTheme.styledButton("删除选中", EditorTheme.ACCENT_RED);
        controls.add(placeBtn);
        controls.add(deleteBtn);

        JLabel hint = new JLabel("  点击顶部小节标尺可实时跳转播放位置");
        hint.setForeground(EditorTheme.TEXT_SECONDARY);
        controls.add(hint);

        add(controls, BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(canvas);
        scroll.getHorizontalScrollBar().setUnitIncrement(40);
        add(scroll, BorderLayout.CENTER);

        placeBtn.addActionListener(e -> {
            int tIdx = trackCombo.getSelectedIndex();
            String pid = (String) patternCombo.getSelectedItem();
            if (tIdx >= 0 && pid != null) {
                long startBar = ((Number) startBarSpinner.getValue()).longValue() - 1L;
                int reps = ((Number) repeatSpinner.getValue()).intValue();
                model.addArrangementEntry(tIdx, pid, startBar * model.ppq() * 4L, reps);
            }
        });

        deleteBtn.addActionListener(e -> {
            if (selectedEntryIndex >= 0) {
                model.removeArrangementEntry(selectedEntryIndex);
                selectedEntryIndex = -1;
            }
        });

        refreshFromModel();
    }

    public void refreshFromModel() {
        trackCombo.removeAllItems();
        for (TrackDef t : model.tracks()) {
            trackCombo.addItem(String.format("%02d: %s", t.index(), t.name()));
        }
        patternCombo.removeAllItems();
        for (String pid : model.patterns().keySet()) {
            patternCombo.addItem(pid);
        }
        canvas.updatePreferredSize();
        canvas.repaint();
    }

    public void repaintPlayhead() {
        canvas.repaint();
    }

    private int busIndexFor(String busName) {
        var buses = model.buses();
        for (int i = 0; i < buses.size(); i++) {
            if (buses.get(i).name().equals(busName)) return i;
        }
        return 0;
    }

    private final class TimelineCanvas extends JPanel {
        private static final int HEADER_WIDTH = 165;
        private static final int RULER_HEIGHT = 28;
        private static final int LANE_HEIGHT = 38;
        private static final int PX_PER_BAR = 44;

        TimelineCanvas() {
            setBackground(EditorTheme.BG_DARKEST);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    long barTicks = model.ppq() * 4L;
                    if (e.getX() < HEADER_WIDTH) return;
                    double barPos = (e.getX() - HEADER_WIDTH) / (double) PX_PER_BAR;
                    long clickedTick = Math.max(0L, Math.round(barPos * barTicks));

                    if (e.getY() < RULER_HEIGHT) {
                        model.seekToTick(clickedTick);
                        repaint();
                        return;
                    }

                    int clickedTrack = (e.getY() - RULER_HEIGHT) / LANE_HEIGHT;
                    List<ArrangementEntry> arrg = model.arrangement();
                    selectedEntryIndex = -1;
                    for (int i = 0; i < arrg.size(); i++) {
                        ArrangementEntry ae = arrg.get(i);
                        if (ae.trackIndex() != clickedTrack) continue;
                        Pattern p = model.patterns().get(ae.patternId());
                        if (p == null) continue;
                        long end = ae.startTick() + p.lengthTicks() * ae.repeatCount();
                        if (clickedTick >= ae.startTick() && clickedTick <= end) {
                            selectedEntryIndex = i;
                            break;
                        }
                    }
                    repaint();
                }
            });
        }

        void updatePreferredSize() {
            long barTicks = model.ppq() * 4L;
            int bars = Math.max(16, (int) Math.ceil(model.lengthTicks() / (double) barTicks) + 4);
            int w = HEADER_WIDTH + bars * PX_PER_BAR + 40;
            int h = RULER_HEIGHT + Math.max(6, model.tracks().size()) * LANE_HEIGHT + 20;
            setPreferredSize(new Dimension(Math.max(900, w), h));
            revalidate();
        }

        @Override
        protected void paintComponent(Graphics gRaw) {
            super.paintComponent(gRaw);
            Graphics2D g = (Graphics2D) gRaw;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            long barTicks = model.ppq() * 4L;
            int totalBars = Math.max(16, (int) Math.ceil(model.lengthTicks() / (double) barTicks) + 2);
            List<TrackDef> tracks = model.tracks();

            // Ruler
            g.setColor(EditorTheme.BG_PANEL);
            g.fillRect(0, 0, getWidth(), RULER_HEIGHT);
            for (int b = 0; b <= totalBars; b++) {
                int x = HEADER_WIDTH + b * PX_PER_BAR;
                g.setColor((b % 4 == 0) ? EditorTheme.GRID_BAR_LINE : EditorTheme.GRID_LINE);
                g.drawLine(x, 0, x, RULER_HEIGHT + tracks.size() * LANE_HEIGHT);
                if (b % 4 == 0) {
                    g.setColor(EditorTheme.TEXT_PRIMARY);
                    g.setFont(EditorTheme.FONT_BOLD.deriveFont(11f));
                    g.drawString("小节 " + (b + 1), x + 4, 18);
                }
            }

            // Track lanes
            for (int i = 0; i < tracks.size(); i++) {
                TrackDef t = tracks.get(i);
                int y = RULER_HEIGHT + i * LANE_HEIGHT;
                g.setColor((i % 2 == 0) ? EditorTheme.BG_GRID_LIGHT : EditorTheme.BG_GRID_DARK);
                g.fillRect(HEADER_WIDTH, y, totalBars * PX_PER_BAR, LANE_HEIGHT);
                g.setColor(EditorTheme.GRID_LINE);
                g.drawLine(0, y + LANE_HEIGHT, HEADER_WIDTH + totalBars * PX_PER_BAR, y + LANE_HEIGHT);

                Color busCol = EditorTheme.busColor(busIndexFor(t.busName()));
                g.setColor(EditorTheme.BG_ELEVATED);
                g.fillRect(0, y, HEADER_WIDTH - 1, LANE_HEIGHT - 1);
                g.setColor(busCol);
                g.fillRect(0, y, 5, LANE_HEIGHT - 1);
                g.setColor(EditorTheme.TEXT_PRIMARY);
                g.setFont(EditorTheme.FONT_BOLD.deriveFont(11f));
                g.drawString(String.format("%02d %s", t.index(), t.name()), 12, y + 16);
                g.setColor(EditorTheme.TEXT_SECONDARY);
                g.setFont(EditorTheme.FONT_MONO.deriveFont(10f));
                g.drawString(t.busName() + " / " + t.instrumentId(), 12, y + 30);
            }

            // Arrangement blocks
            List<ArrangementEntry> entries = model.arrangement();
            for (int i = 0; i < entries.size(); i++) {
                ArrangementEntry ae = entries.get(i);
                if (ae.trackIndex() >= tracks.size()) continue;
                Pattern p = model.patterns().get(ae.patternId());
                if (p == null) continue;

                TrackDef t = tracks.get(ae.trackIndex());
                Color baseCol = EditorTheme.busColor(busIndexFor(t.busName()));
                int y = RULER_HEIGHT + ae.trackIndex() * LANE_HEIGHT + 4;
                int x1 = HEADER_WIDTH + (int) Math.round((ae.startTick() / (double) barTicks) * PX_PER_BAR);
                long durTicks = p.lengthTicks() * ae.repeatCount();
                int w = Math.max(12, (int) Math.round((durTicks / (double) barTicks) * PX_PER_BAR));

                g.setColor(new Color(baseCol.getRed(), baseCol.getGreen(), baseCol.getBlue(), 165));
                g.fillRoundRect(x1 + 1, y, w - 2, LANE_HEIGHT - 8, 6, 6);
                g.setColor(i == selectedEntryIndex ? Color.WHITE : baseCol.brighter());
                g.drawRoundRect(x1 + 1, y, w - 2, LANE_HEIGHT - 8, 6, 6);

                if (w > 28) {
                    g.setColor(Color.BLACK);
                    g.setFont(EditorTheme.FONT_BOLD.deriveFont(10f));
                    String label = ae.repeatCount() > 1 ? ae.patternId() + " x" + ae.repeatCount() : ae.patternId();
                    g.drawString(label, x1 + 6, y + 19);
                }
            }

            // Live playhead
            int px = HEADER_WIDTH + (int) Math.round((model.currentTick() / (double) barTicks) * PX_PER_BAR);
            g.setColor(EditorTheme.ACCENT_AMBER);
            g.drawLine(px, 0, px, RULER_HEIGHT + tracks.size() * LANE_HEIGHT);
            g.fillPolygon(new int[]{px - 5, px + 5, px}, new int[]{0, 0, 9}, 3);
        }
    }
}
