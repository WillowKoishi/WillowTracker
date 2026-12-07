package willow.music.tracker.editor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Insets;

/**
 * 1990s Classic Tracker (FastTracker II / Impulse Tracker / ProTracker) retro hardware palette,
 * 3D pixel-beveled borders, and crisp Chinese + monospace typography.
 */
public final class RetroTrackerStyle {

    // Classic FT2 / Impulse Tracker steel-slate & CRT phosphor palette
    public static final Color BG_CHASSIS     = new Color(26, 32, 46);
    public static final Color BG_PANEL       = new Color(34, 42, 60);
    public static final Color BG_BUTTON      = new Color(46, 57, 82);
    public static final Color BG_CRT         = new Color(8, 12, 20);
    public static final Color BG_CRT_ALT     = new Color(13, 19, 31);
    public static final Color BG_ROW_BEAT    = new Color(18, 28, 46);
    public static final Color BG_ROW_BAR     = new Color(26, 40, 66);
    public static final Color BG_PLAYHEAD    = new Color(28, 72, 126);
    public static final Color BG_CURSOR_NAV  = new Color(46, 98, 158);
    public static final Color BG_CURSOR_REC  = new Color(145, 36, 46);

    public static final Color BEVEL_LIGHT    = new Color(78, 96, 132);
    public static final Color BEVEL_DARK     = new Color(11, 15, 24);
    public static final Color GRID_LINE      = new Color(30, 42, 64);

    public static final Color TEXT_BRIGHT    = new Color(235, 244, 255);
    public static final Color TEXT_DIM       = new Color(142, 162, 196);
    public static final Color TEXT_EMPTY     = new Color(46, 60, 88);
    public static final Color COL_ROW_NUM    = new Color(130, 154, 194);
    public static final Color COL_ROW_BAR    = new Color(248, 212, 98);
    public static final Color COL_NOTE       = new Color(156, 232, 255);
    public static final Color COL_NOTE_OFF   = new Color(244, 114, 142);
    public static final Color COL_INST       = new Color(246, 186, 66);
    public static final Color COL_VOL        = new Color(78, 230, 148);
    public static final Color COL_SCOPE_L    = new Color(72, 240, 160);
    public static final Color COL_SCOPE_R    = new Color(68, 204, 252);
    public static final Color COL_ACCENT_RED = new Color(238, 86, 98);

    public static final Color[] BUS_COLORS = {
            new Color(64, 196, 255),  // melody 旋律
            new Color(176, 134, 255), // harmony 和弦
            new Color(252, 156, 68),  // bass 低音
            new Color(52, 224, 196),  // modulation 调制
            new Color(246, 118, 178)  // rhythm 节奏
    };

    public static final Font FONT_UI = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    public static final Font FONT_UI_BOLD = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    public static final Font FONT_UI_SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
    public static final Font FONT_MONO = new Font(Font.MONOSPACED, Font.BOLD, 13);
    public static final Font FONT_MONO_SM = new Font(Font.MONOSPACED, Font.BOLD, 11);
    public static final Font FONT_TITLE = new Font(Font.SANS_SERIF, Font.BOLD, 13);

    private RetroTrackerStyle() {
    }

    public static Color busColor(String busName) {
        if (busName == null) return BUS_COLORS[0];
        return switch (busName) {
            case "melody" -> BUS_COLORS[0];
            case "harmony" -> BUS_COLORS[1];
            case "bass" -> BUS_COLORS[2];
            case "modulation" -> BUS_COLORS[3];
            case "rhythm" -> BUS_COLORS[4];
            default -> BUS_COLORS[0];
        };
    }

    public static String busNameZh(String busName) {
        if (busName == null) return "总线";
        return switch (busName) {
            case "melody" -> "旋律";
            case "harmony" -> "和弦";
            case "bass" -> "低音";
            case "modulation" -> "调制";
            case "rhythm" -> "节奏";
            default -> busName;
        };
    }

    public static Border raisedBevel() {
        return new PixelBevelBorder(true);
    }

    public static Border sunkenBevel() {
        return new PixelBevelBorder(false);
    }

    public static JButton retroButton(String text) {
        return retroButton(text, null);
    }

    public static JButton retroButton(String text, Color tint) {
        JButton b = new JButton(text);
        b.setFont(FONT_UI_BOLD);
        b.setForeground(tint != null ? Color.BLACK : TEXT_BRIGHT);
        b.setBackground(tint != null ? tint : BG_BUTTON);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setMargin(new Insets(2, 6, 2, 6));
        b.setBorder(BorderFactory.createCompoundBorder(raisedBevel(), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
        return b;
    }

    public static JToggleButton retroToggle(String text, Color activeColor) {
        JToggleButton b = new JToggleButton(text);
        b.setFont(FONT_UI_BOLD);
        b.setForeground(TEXT_BRIGHT);
        b.setBackground(BG_BUTTON);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setMargin(new Insets(2, 6, 2, 6));
        b.setBorder(BorderFactory.createCompoundBorder(raisedBevel(), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
        b.addChangeListener(e -> {
            if (b.isSelected()) {
                b.setBackground(activeColor);
                b.setForeground(Color.BLACK);
                b.setBorder(BorderFactory.createCompoundBorder(sunkenBevel(), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
            } else {
                b.setBackground(BG_BUTTON);
                b.setForeground(TEXT_BRIGHT);
                b.setBorder(BorderFactory.createCompoundBorder(raisedBevel(), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
            }
        });
        return b;
    }

    private static final class PixelBevelBorder implements Border {
        private final boolean raised;

        PixelBevelBorder(boolean raised) {
            this.raised = raised;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Color top = raised ? BEVEL_LIGHT : BEVEL_DARK;
            Color bot = raised ? BEVEL_DARK : BEVEL_LIGHT;
            g.setColor(top);
            g.drawLine(x, y, x + w - 2, y);
            g.drawLine(x, y, x, y + h - 2);
            g.setColor(bot);
            g.drawLine(x, y + h - 1, x + w - 1, y + h - 1);
            g.drawLine(x + w - 1, y, x + w - 1, y + h - 1);
        }

        @Override
        public Insets getBorderInsets(Component c) {
            return new Insets(2, 2, 2, 2);
        }

        @Override
        public boolean isBorderOpaque() {
            return true;
        }
    }
}
