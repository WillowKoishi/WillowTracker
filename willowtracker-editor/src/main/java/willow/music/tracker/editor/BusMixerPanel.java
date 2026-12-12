package willow.music.tracker.editor;

import willow.music.tracker.core.sequencer.BusDef;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * 底部常驻 5-Bus 交互混音台（全中文）：支持每条隔离总线独立音量推子、独奏、
 * 500 ms 平滑「定律静音」（真理之书交互接口实时演示）与主输出立体声实时电平表。
 */
public final class BusMixerPanel extends JPanel {

    private final EditorProjectModel model;
    private final JPanel stripsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
    private final List<JToggleButton> muteButtons = new ArrayList<>();
    private final List<JToggleButton> soloButtons = new ArrayList<>();
    private final List<JLabel> liveGainLabels = new ArrayList<>();
    private final MasterMeterCanvas meterCanvas = new MasterMeterCanvas();

    public BusMixerPanel(EditorProjectModel model) {
        super(new BorderLayout(10, 4));
        this.model = model;
        setBackground(EditorTheme.BG_DARKEST);
        setBorder(EditorTheme.cardBorder("五总线交互混音台（Post-FX 增益 · 支持 500 ms 平滑定律淡入淡出）"));
        setPreferredSize(new Dimension(1100, 178));

        stripsPanel.setBackground(EditorTheme.BG_DARKEST);
        add(stripsPanel, BorderLayout.CENTER);

        // Right master section: stereo meter + Book-of-Truth All-Mute / Restore All buttons
        JPanel masterBox = new JPanel(new BorderLayout(8, 6));
        masterBox.setBackground(EditorTheme.BG_PANEL);
        masterBox.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        masterBox.setPreferredSize(new Dimension(240, 150));

        meterCanvas.setPreferredSize(new Dimension(64, 130));
        masterBox.add(meterCanvas, BorderLayout.WEST);

        JPanel masterBtns = new JPanel(new GridLayout(3, 1, 0, 6));
        masterBtns.setBackground(EditorTheme.BG_PANEL);

        JLabel masterLbl = new JLabel("主输出 (-1 dBFS 限幅)", SwingConstants.CENTER);
        masterLbl.setFont(EditorTheme.FONT_BOLD);
        masterLbl.setForeground(EditorTheme.ACCENT_CYAN);

        JButton muteAllBtn = EditorTheme.styledButton("全部静音 (500ms)", EditorTheme.ACCENT_RED);
        JButton restoreAllBtn = EditorTheme.styledButton("全部恢复 (500ms)", EditorTheme.ACCENT_GREEN);

        muteAllBtn.addActionListener(e -> {
            model.setAllBusesMuted(true, 500.0f);
            syncButtonsFromModel();
        });
        restoreAllBtn.addActionListener(e -> {
            model.setAllBusesMuted(false, 500.0f);
            syncButtonsFromModel();
        });

        masterBtns.add(masterLbl);
        masterBtns.add(muteAllBtn);
        masterBtns.add(restoreAllBtn);
        masterBox.add(masterBtns, BorderLayout.CENTER);

        add(masterBox, BorderLayout.EAST);
        refreshFromModel();
    }

    public void refreshFromModel() {
        stripsPanel.removeAll();
        muteButtons.clear();
        soloButtons.clear();
        liveGainLabels.clear();

        List<BusDef> buses = model.buses();
        for (int i = 0; i < buses.size(); i++) {
            final int busIdx = i;
            BusDef bus = buses.get(i);
            Color accent = EditorTheme.busColor(i);

            JPanel strip = new JPanel();
            strip.setLayout(new BoxLayout(strip, BoxLayout.Y_AXIS));
            strip.setBackground(EditorTheme.BG_PANEL);
            strip.setPreferredSize(new Dimension(156, 142));
            strip.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(accent.darker(), 1),
                    BorderFactory.createEmptyBorder(5, 7, 5, 7)));

            JLabel nameLbl = new JLabel(busDisplayName(bus.name()));
            nameLbl.setFont(EditorTheme.FONT_BOLD);
            nameLbl.setForeground(accent);
            nameLbl.setAlignmentX(CENTER_ALIGNMENT);
            strip.add(nameLbl);

            JLabel liveGainLbl = new JLabel("实时增益: 100%");
            liveGainLbl.setFont(EditorTheme.FONT_MONO.deriveFont(10f));
            liveGainLbl.setForeground(EditorTheme.TEXT_SECONDARY);
            liveGainLbl.setAlignmentX(CENTER_ALIGNMENT);
            liveGainLabels.add(liveGainLbl);
            strip.add(liveGainLbl);

            JSlider fader = new JSlider(0, 150, Math.round(model.busFaderGain(i) * 100));
            fader.setBackground(EditorTheme.BG_PANEL);
            fader.addChangeListener(e -> model.setBusFaderGain(busIdx, fader.getValue() / 100.0f, 35.0f));
            strip.add(fader);

            JPanel btnRow = new JPanel(new GridLayout(1, 2, 4, 0));
            btnRow.setBackground(EditorTheme.BG_PANEL);
            JToggleButton muteBtn = EditorTheme.styledToggle("定律静音", EditorTheme.ACCENT_RED);
            JToggleButton soloBtn = EditorTheme.styledToggle("独奏", EditorTheme.ACCENT_AMBER);
            muteBtn.setSelected(model.isBusMuted(i));
            soloBtn.setSelected(model.isBusSoloed(i));

            muteBtn.addActionListener(e -> model.setBusMuted(busIdx, muteBtn.isSelected(), 500.0f));
            soloBtn.addActionListener(e -> model.setBusSoloed(busIdx, soloBtn.isSelected(), 120.0f));

            muteButtons.add(muteBtn);
            soloButtons.add(soloBtn);
            btnRow.add(muteBtn);
            btnRow.add(soloBtn);
            strip.add(Box.createVerticalStrut(4));
            strip.add(btnRow);

            stripsPanel.add(strip);
        }
        stripsPanel.revalidate();
        stripsPanel.repaint();
    }

    public void syncButtonsFromModel() {
        for (int i = 0; i < muteButtons.size(); i++) {
            muteButtons.get(i).setSelected(model.isBusMuted(i));
            soloButtons.get(i).setSelected(model.isBusSoloed(i));
        }
    }

    public void repaintMeters() {
        for (int i = 0; i < liveGainLabels.size(); i++) {
            int pct = Math.round(model.liveBusGain(i) * 100.0f);
            liveGainLabels.get(i).setText("实时增益: " + pct + "%");
        }
        meterCanvas.repaint();
    }

    private static String busDisplayName(String busName) {
        return switch (busName.toLowerCase()) {
            case "melody" -> "主旋律 (melody)";
            case "harmony" -> "和声 (harmony)";
            case "bass" -> "低音 (bass)";
            case "modulation" -> "调制铺底 (mod)";
            case "rhythm" -> "节奏鼓组 (rhythm)";
            default -> busName;
        };
    }

    private final class MasterMeterCanvas extends JPanel {
        MasterMeterCanvas() {
            setBackground(EditorTheme.BG_DARKEST);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int w = getWidth();
            int h = getHeight();
            g.setColor(EditorTheme.BG_DARKEST);
            g.fillRect(0, 0, w, h);

            drawBar(g, 10, 10, 18, h - 26, model.masterPeakL(), "L");
            drawBar(g, 34, 10, 18, h - 26, model.masterPeakR(), "R");
        }

        private void drawBar(Graphics g, int x, int y, int bw, int bh, float peak, String ch) {
            g.setColor(EditorTheme.BG_GRID_LIGHT);
            g.fillRect(x, y, bw, bh);
            float clamped = Math.max(0.0f, Math.min(1.0f, peak));
            int filled = Math.round(clamped * bh);
            if (filled > 0) {
                int greenH = Math.min(filled, (int) (bh * 0.70));
                g.setColor(EditorTheme.ACCENT_GREEN);
                g.fillRect(x + 1, y + bh - greenH, bw - 2, greenH);

                if (filled > bh * 0.70) {
                    int amberH = Math.min(filled, (int) (bh * 0.88)) - (int) (bh * 0.70);
                    g.setColor(EditorTheme.ACCENT_AMBER);
                    g.fillRect(x + 1, y + bh - (int) (bh * 0.70) - amberH, bw - 2, amberH);
                }
                if (filled > bh * 0.88) {
                    int redH = filled - (int) (bh * 0.88);
                    g.setColor(EditorTheme.ACCENT_RED);
                    g.fillRect(x + 1, y + bh - filled, bw - 2, redH);
                }
            }
            g.setColor(EditorTheme.TEXT_SECONDARY);
            g.setFont(EditorTheme.FONT_MONO.deriveFont(10f));
            g.drawString(ch, x + 5, y + bh + 12);
        }
    }
}
