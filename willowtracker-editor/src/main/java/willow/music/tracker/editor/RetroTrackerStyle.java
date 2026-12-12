package willow.music.tracker.editor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.util.Set;

/**
 * 1980s/90s Outrun Synthwave × Classic Tracker (FastTracker II / Impulse Tracker) hardware palette,
 * neon-beveled CRT frames, and unified native CJK+Latin typography (preventing macOS composite glyph drops).
 */
public final class RetroTrackerStyle {

    // Outrun Synthwave midnight-violet hardware chassis & deep obsidian CRT palette
    public static final Color BG_CHASSIS     = new Color(18, 11, 36);   // #120B24 deep midnight violet
    public static final Color BG_PANEL       = new Color(27, 17, 54);   // #1B1136 dusk indigo rack
    public static final Color BG_BUTTON      = new Color(44, 27, 86);   // #2C1B56 electric violet keycap
    public static final Color BG_CRT         = new Color(8, 3, 19);     // #080313 obsidian-violet CRT glass
    public static final Color BG_CRT_ALT     = new Color(15, 8, 32);    // #0F0820 recessed dark violet
    public static final Color BG_ROW_BEAT    = new Color(22, 12, 46);   // #160C2E beat stripe
    public static final Color BG_ROW_BAR     = new Color(36, 18, 70);   // #241246 bar stripe
    public static final Color BG_PLAYHEAD    = new Color(68, 20, 108);  // #44146C neon magenta-violet bar
    public static final Color BG_CURSOR_NAV  = new Color(0, 104, 148);  // electric cyan cursor
    public static final Color BG_CURSOR_REC  = new Color(168, 24, 92);  // hot synthwave pink rec cursor

    public static final Color BEVEL_LIGHT    = new Color(122, 70, 188); // #7A46BC glowing violet rim
    public static final Color BEVEL_DARK     = new Color(8, 4, 18);     // deep shadow rim
    public static final Color GRID_LINE      = new Color(48, 28, 88);   // #301C58 retro violet grid
    public static final Color GRID_GLOW      = new Color(92, 42, 152);  // subtle CRT horizon grid

    public static final Color TEXT_BRIGHT    = new Color(244, 240, 255);
    public static final Color TEXT_DIM       = new Color(168, 148, 212);
    public static final Color TEXT_EMPTY     = new Color(64, 46, 104);
    public static final Color COL_ROW_NUM    = new Color(154, 134, 208);
    public static final Color COL_ROW_BAR    = new Color(255, 209, 102); // #FFD166 sunset gold
    public static final Color COL_NOTE       = new Color(0, 240, 255);   // #00F0FF laser cyan
    public static final Color COL_NOTE_OFF   = new Color(255, 46, 151);  // #FF2E97 hot synthwave pink
    public static final Color COL_INST       = new Color(255, 184, 48);  // #FFB830 outrun amber
    public static final Color COL_VOL        = new Color(42, 245, 152);  // #2AF598 hyper mint
    public static final Color COL_SCOPE_L    = new Color(0, 240, 255);   // laser cyan L trace
    public static final Color COL_SCOPE_R    = new Color(255, 46, 151);  // hot magenta R trace
    public static final Color COL_ACCENT_RED = new Color(255, 46, 151);  // hot synthwave pink

    public static final Color[] BUS_COLORS = {
            new Color(0, 240, 255),   // melody 旋律 — laser cyan
            new Color(199, 125, 255), // harmony 和弦 — neon orchid
            new Color(255, 159, 28),  // bass 低音 — sunset orange
            new Color(42, 245, 152),  // modulation 调制 — hyper mint
            new Color(255, 46, 151)   // rhythm 节奏 — hot synthwave pink
    };

    private static final String CJK_FAMILY = resolveFontFamily(
            new String[]{"PingFang SC", "Hiragino Sans GB", "Heiti SC", "Microsoft YaHei", "Noto Sans CJK SC"},
            Font.SANS_SERIF);
    private static final String MONO_ASCII_FAMILY = resolveFontFamily(
            new String[]{"Menlo", "SF Mono", "JetBrains Mono", "Consolas", "DejaVu Sans Mono"},
            Font.MONOSPACED);

    // Unified CJK+Latin physical fonts (prevents mixed-script composite fallback glyph eviction on macOS!)
    public static final Font FONT_UI       = new Font(CJK_FAMILY, Font.PLAIN, 12);
    public static final Font FONT_UI_BOLD  = new Font(CJK_FAMILY, Font.BOLD, 12);
    public static final Font FONT_UI_SMALL = new Font(CJK_FAMILY, Font.PLAIN, 11);
    public static final Font FONT_UI_MICRO = new Font(CJK_FAMILY, Font.BOLD, 10);
    public static final Font FONT_TITLE    = new Font(CJK_FAMILY, Font.BOLD, 13);

    // Pure-ASCII monospace for tracker note cells (C-5, 01, 78, 00..3F)
    public static final Font FONT_MONO     = new Font(MONO_ASCII_FAMILY, Font.BOLD, 13);
    public static final Font FONT_MONO_SM  = new Font(CJK_FAMILY, Font.PLAIN, 11);
    public static final Font FONT_MONO_ASCII_SM = new Font(MONO_ASCII_FAMILY, Font.BOLD, 11);

    private RetroTrackerStyle() {
    }

    public static String resolveCjkFamily() {
        return CJK_FAMILY;
    }

    public static String resolveMonoFamily() {
        return MONO_ASCII_FAMILY;
    }

    private static String resolveFontFamily(String[] preferred, String fallback) {
        try {
            Set<String> available = Set.of(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            for (String candidate : preferred) {
                if (available.contains(candidate)) {
                    return candidate;
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback;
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
        b.setMargin(new Insets(2, 4, 2, 4));
        b.setBorder(BorderFactory.createCompoundBorder(raisedBevel(), BorderFactory.createEmptyBorder(2, 5, 2, 5)));
        return b;
    }

    public static JToggleButton retroToggle(String text, Color activeColor) {
        JToggleButton b = new JToggleButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(isSelected() ? activeColor : BG_BUTTON);
                g.fillRect(0, 0, getWidth(), getHeight());
                super.paintComponent(g);
            }
        };
        b.setFont(FONT_UI_BOLD);
        b.setForeground(TEXT_BRIGHT);
        b.setBackground(BG_BUTTON);
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setFocusPainted(false);
        b.setMargin(new Insets(2, 4, 2, 4));
        b.setBorder(BorderFactory.createCompoundBorder(raisedBevel(), BorderFactory.createEmptyBorder(2, 5, 2, 5)));
        b.addChangeListener(e -> {
            if (b.isSelected()) {
                b.setForeground(Color.BLACK);
                b.setBorder(BorderFactory.createCompoundBorder(sunkenBevel(), BorderFactory.createEmptyBorder(2, 5, 2, 5)));
            } else {
                b.setForeground(TEXT_BRIGHT);
                b.setBorder(BorderFactory.createCompoundBorder(raisedBevel(), BorderFactory.createEmptyBorder(2, 5, 2, 5)));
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
