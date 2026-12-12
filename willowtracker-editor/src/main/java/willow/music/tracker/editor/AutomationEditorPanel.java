package willow.music.tracker.editor;

import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.sequencer.TrackDef;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Interactive Cross-Pattern Automation Curve Editor supporting STEP, LINEAR, and LOGARITHMIC
 * interpolation (with log-scaled frequency axis for Track Filter Cutoff Hz).
 */
public final class AutomationEditorPanel extends JPanel {

    private final EditorProjectModel model;
    private final JComboBox<String> laneCombo = new JComboBox<>();
    private final JComboBox<AutomationCurve.Interpolation> modeCombo =
            new JComboBox<>(AutomationCurve.Interpolation.values());
    private final JComboBox<String> newTrackCombo = new JComboBox<>();
    private final CurveCanvas canvas = new CurveCanvas();

    private int selectedLaneIdx = 0;
    private boolean updating = false;

    public AutomationEditorPanel(EditorProjectModel model) {
        super(new BorderLayout(6, 6));
        this.model = model;
        setBackground(EditorTheme.BG_DARKEST);
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        bar.setBackground(EditorTheme.BG_PANEL);
        bar.add(new JLabel("自动化包络线："));
        bar.add(laneCombo);
        bar.add(new JLabel("插值模式："));
        modeCombo.setSelectedItem(AutomationCurve.Interpolation.LOG);
        bar.add(modeCombo);

        bar.add(new JLabel("  新建滤波截止频率曲线："));
        bar.add(newTrackCombo);
        JButton addLaneBtn = EditorTheme.styledButton("+ 添加曲线", EditorTheme.ACCENT_GREEN);
        bar.add(addLaneBtn);

        JLabel hint = new JLabel("  左键点击/拖拽：添加或移动控制点  |  右键：删除控制点");
        hint.setForeground(EditorTheme.TEXT_SECONDARY);
        bar.add(hint);

        add(bar, BorderLayout.NORTH);
        add(canvas, BorderLayout.CENTER);

        laneCombo.addActionListener(e -> {
            if (!updating) {
                selectedLaneIdx = Math.max(0, laneCombo.getSelectedIndex());
                canvas.repaint();
            }
        });

        addLaneBtn.addActionListener(e -> {
            int tIdx = newTrackCombo.getSelectedIndex();
            if (tIdx >= 0) {
                long len = Math.max(model.ppq() * 4L, model.lengthTicks());
                AutomationCurve c = AutomationCurve.trackFilterCutoff(tIdx)
                        .log(0L, 450.0f)
                        .log(len / 2, 2600.0f)
                        .log(len, 900.0f)
                        .build();
                model.setAutomation(-1, c);
                selectedLaneIdx = model.automations().size() - 1;
                refreshFromModel();
            }
        });

        refreshFromModel();
    }

    public void refreshFromModel() {
        updating = true;
        try {
            laneCombo.removeAllItems();
            List<AutomationCurve> lanes = model.automations();
            for (int i = 0; i < lanes.size(); i++) {
                AutomationCurve c = lanes.get(i);
                laneCombo.addItem(i + ": " + c.targetType().name() + " [#" + c.targetIndex() + "]");
            }
            if (selectedLaneIdx >= lanes.size()) {
                selectedLaneIdx = Math.max(0, lanes.size() - 1);
            }
            if (!lanes.isEmpty()) {
                laneCombo.setSelectedIndex(selectedLaneIdx);
            }

            newTrackCombo.removeAllItems();
            for (TrackDef t : model.tracks()) {
                newTrackCombo.addItem(String.format("%02d: %s", t.index(), t.name()));
            }
        } finally {
            updating = false;
        }
        canvas.repaint();
    }

    public void repaintPlayhead() {
        canvas.repaint();
    }

    private AutomationCurve currentLane() {
        List<AutomationCurve> lanes = model.automations();
        if (lanes.isEmpty() || selectedLaneIdx < 0 || selectedLaneIdx >= lanes.size()) return null;
        return lanes.get(selectedLaneIdx);
    }

    private final class CurveCanvas extends JPanel {
        private static final int PAD_L = 68;
        private static final int PAD_R = 24;
        private static final int PAD_T = 26;
        private static final int PAD_B = 30;
        private static final float MIN_HZ = 100.0f;
        private static final float MAX_HZ = 8000.0f;

        private int draggingPointIdx = -1;

        CurveCanvas() {
            setBackground(EditorTheme.BG_DARKEST);
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    AutomationCurve lane = currentLane();
                    if (lane == null) return;
                    List<AutomationCurve.Point> pts = new ArrayList<>(lane.points());
                    int hit = findPointAt(lane, e.getX(), e.getY());

                    if (e.getButton() == MouseEvent.BUTTON3) {
                        if (hit >= 0 && pts.size() > 1) {
                            pts.remove(hit);
                            commitLane(lane, pts);
                        }
                        return;
                    }
                    if (e.getButton() == MouseEvent.BUTTON1) {
                        if (hit >= 0) {
                            draggingPointIdx = hit;
                        } else {
                            long tick = xToTick(e.getX());
                            float val = yToValue(lane, e.getY());
                            AutomationCurve.Interpolation mode =
                                    (AutomationCurve.Interpolation) modeCombo.getSelectedItem();
                            pts.add(new AutomationCurve.Point(tick, val,
                                    mode != null ? mode : AutomationCurve.Interpolation.LOG));
                            pts.sort(Comparator.comparingLong(AutomationCurve.Point::tick));
                            commitLane(lane, pts);
                            draggingPointIdx = findPointAt(currentLane(), e.getX(), e.getY());
                        }
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    AutomationCurve lane = currentLane();
                    if (lane == null || draggingPointIdx < 0) return;
                    List<AutomationCurve.Point> pts = new ArrayList<>(lane.points());
                    if (draggingPointIdx >= pts.size()) return;
                    AutomationCurve.Point old = pts.get(draggingPointIdx);
                    long tick = xToTick(e.getX());
                    float val = yToValue(lane, e.getY());
                    pts.set(draggingPointIdx, new AutomationCurve.Point(tick, val, old.interpolation()));
                    pts.sort(Comparator.comparingLong(AutomationCurve.Point::tick));
                    commitLane(lane, pts);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    draggingPointIdx = -1;
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void commitLane(AutomationCurve template, List<AutomationCurve.Point> pts) {
            AutomationCurve.Builder b = template.hasStableTarget()
                    ? AutomationCurve.forTarget(template.stableTarget())
                    : switch (template.targetType()) {
                        case TRACK_FILTER_CUTOFF_HZ -> AutomationCurve.trackFilterCutoff(template.targetIndex());
                        case TRACK_GAIN -> AutomationCurve.trackGain(template.targetIndex());
                        case TRACK_PAN -> AutomationCurve.trackPan(template.targetIndex());
                        case BUS_GAIN -> AutomationCurve.busGain(template.targetIndex());
                        case BUS_WIDTH -> AutomationCurve.busWidth(template.targetIndex());
                        case EFFECT_WET -> throw new IllegalStateException("EFFECT_WET requires stable target");
                    };
            for (AutomationCurve.Point p : pts) {
                b.point(p.tick(), p.value(), p.interpolation());
            }
            model.setAutomation(selectedLaneIdx, b.build());
        }

        private int findPointAt(AutomationCurve lane, int mx, int my) {
            if (lane == null) return -1;
            List<AutomationCurve.Point> pts = lane.points();
            for (int i = 0; i < pts.size(); i++) {
                int px = tickToX(pts.get(i).tick());
                int py = valueToY(lane, pts.get(i).value());
                if (Math.hypot(mx - px, my - py) <= 10.0) {
                    return i;
                }
            }
            return -1;
        }

        private int tickToX(long tick) {
            long len = Math.max(1L, model.lengthTicks());
            int plotW = Math.max(100, getWidth() - PAD_L - PAD_R);
            return PAD_L + (int) Math.round((tick / (double) len) * plotW);
        }

        private long xToTick(int x) {
            long len = Math.max(1L, model.lengthTicks());
            int plotW = Math.max(100, getWidth() - PAD_L - PAD_R);
            double norm = Math.max(0.0, Math.min(1.0, (x - PAD_L) / (double) plotW));
            return Math.round(norm * len);
        }

        private int valueToY(AutomationCurve lane, float val) {
            int plotH = Math.max(80, getHeight() - PAD_T - PAD_B);
            double norm;
            if (lane.targetType() == AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ) {
                double clamped = Math.max(MIN_HZ, Math.min(MAX_HZ, val));
                norm = Math.log(clamped / MIN_HZ) / Math.log(MAX_HZ / MIN_HZ);
            } else {
                norm = Math.max(0.0, Math.min(1.5, val)) / 1.5;
            }
            return PAD_T + (int) Math.round((1.0 - norm) * plotH);
        }

        private float yToValue(AutomationCurve lane, int y) {
            int plotH = Math.max(80, getHeight() - PAD_T - PAD_B);
            double norm = Math.max(0.0, Math.min(1.0, 1.0 - (y - PAD_T) / (double) plotH));
            if (lane.targetType() == AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ) {
                return (float) (MIN_HZ * Math.pow(MAX_HZ / MIN_HZ, norm));
            }
            return (float) (norm * 1.5);
        }

        @Override
        protected void paintComponent(Graphics gRaw) {
            super.paintComponent(gRaw);
            Graphics2D g = (Graphics2D) gRaw;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int plotW = Math.max(100, getWidth() - PAD_L - PAD_R);
            int plotH = Math.max(80, getHeight() - PAD_T - PAD_B);

            g.setColor(EditorTheme.BG_PANEL);
            g.fillRect(PAD_L, PAD_T, plotW, plotH);
            g.setColor(EditorTheme.GRID_BEAT_LINE);
            g.drawRect(PAD_L, PAD_T, plotW, plotH);

            AutomationCurve lane = currentLane();
            if (lane == null) {
                g.setColor(EditorTheme.TEXT_SECONDARY);
                g.drawString("当前工程暂无自动化曲线，请点击上方「+ 添加曲线」创建跨 Pattern 滤波扫频。", PAD_L + 20, PAD_T + 40);
                return;
            }

            // Horizontal frequency/gain grid lines
            g.setFont(EditorTheme.FONT_MONO.deriveFont(11f));
            if (lane.targetType() == AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ) {
                float[] marks = {100, 200, 400, 800, 1600, 3200, 6400};
                for (float hz : marks) {
                    int y = valueToY(lane, hz);
                    g.setColor(EditorTheme.GRID_LINE);
                    g.drawLine(PAD_L, y, PAD_L + plotW, y);
                    g.setColor(EditorTheme.TEXT_SECONDARY);
                    g.drawString(String.format("%4.0f Hz", hz), 8, y + 4);
                }
            } else {
                for (float v = 0.0f; v <= 1.51f; v += 0.25f) {
                    int y = valueToY(lane, v);
                    g.setColor(EditorTheme.GRID_LINE);
                    g.drawLine(PAD_L, y, PAD_L + plotW, y);
                    g.setColor(EditorTheme.TEXT_SECONDARY);
                    g.drawString(String.format("%.2f", v), 18, y + 4);
                }
            }

            // Sample & draw smooth interpolated curve
            long len = Math.max(1L, model.lengthTicks());
            g.setColor(EditorTheme.ACCENT_GREEN);
            g.setStroke(new BasicStroke(2.2f));
            int prevX = PAD_L;
            int prevY = valueToY(lane, lane.evaluateAtTick(0L));
            for (int px = 2; px <= plotW; px += 2) {
                long t = Math.round((px / (double) plotW) * len);
                int curX = PAD_L + px;
                int curY = valueToY(lane, lane.evaluateAtTick(t));
                g.drawLine(prevX, prevY, curX, curY);
                prevX = curX;
                prevY = curY;
            }

            // Control point handles
            g.setStroke(new BasicStroke(1.2f));
            for (AutomationCurve.Point pt : lane.points()) {
                int x = tickToX(pt.tick());
                int y = valueToY(lane, pt.value());
                g.setColor(EditorTheme.ACCENT_AMBER);
                g.fillOval(x - 5, y - 5, 10, 10);
                g.setColor(Color.WHITE);
                g.drawOval(x - 5, y - 5, 10, 10);
                g.setFont(EditorTheme.FONT_MONO.deriveFont(10f));
                String lbl = lane.targetType() == AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ
                        ? String.format("%.0fHz (%s)", pt.value(), pt.interpolation().name())
                        : String.format("%.2f", pt.value());
                g.drawString(lbl, x + 8, y - 6);
            }

            // Playhead
            int playX = tickToX(model.currentTick());
            g.setColor(EditorTheme.ACCENT_AMBER);
            g.drawLine(playX, PAD_T, playX, PAD_T + plotH);
        }
    }
}
