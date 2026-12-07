package willow.music.tracker.editor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Font;

/**
 * Sleek dark pro-audio DAW theme constants using 100% pure Swing (zero external UI dependencies).
 */
public final class EditorTheme {

    public static final Color BG_DARKEST = new Color(18, 20, 26);
    public static final Color BG_PANEL = new Color(26, 29, 37);
    public static final Color BG_ELEVATED = new Color(36, 40, 52);
    public static final Color BG_GRID_LIGHT = new Color(32, 36, 46);
    public static final Color BG_GRID_DARK = new Color(24, 27, 35);
    public static final Color GRID_LINE = new Color(46, 51, 66);
    public static final Color GRID_BEAT_LINE = new Color(64, 72, 92);
    public static final Color GRID_BAR_LINE = new Color(92, 104, 130);

    public static final Color TEXT_PRIMARY = new Color(235, 240, 248);
    public static final Color TEXT_SECONDARY = new Color(158, 168, 188);
    public static final Color ACCENT_CYAN = new Color(56, 205, 240);
    public static final Color ACCENT_AMBER = new Color(245, 178, 62);
    public static final Color ACCENT_GREEN = new Color(72, 214, 136);
    public static final Color ACCENT_RED = new Color(235, 84, 96);
    public static final Color ACCENT_PURPLE = new Color(168, 118, 250);

    public static final Color[] BUS_COLORS = {
            ACCENT_CYAN,   // melody
            ACCENT_PURPLE, // harmony
            ACCENT_AMBER,  // bass
            ACCENT_GREEN,  // modulation
            ACCENT_RED,    // rhythm
            new Color(102, 178, 255)
    };

    public static final Font FONT_UI = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    public static final Font FONT_BOLD = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    public static final Font FONT_MONO = new Font(Font.MONOSPACED, Font.PLAIN, 12);
    public static final Font FONT_TITLE = new Font(Font.SANS_SERIF, Font.BOLD, 14);

    private EditorTheme() {
    }

    public static Color busColor(int busIndex) {
        return BUS_COLORS[Math.abs(busIndex) % BUS_COLORS.length];
    }

    public static void installLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        UIManager.put("Panel.background", BG_PANEL);
        UIManager.put("Panel.foreground", TEXT_PRIMARY);
        UIManager.put("Label.foreground", TEXT_PRIMARY);
        UIManager.put("Label.font", FONT_UI);
        UIManager.put("TabbedPane.background", BG_DARKEST);
        UIManager.put("TabbedPane.foreground", TEXT_PRIMARY);
        UIManager.put("TabbedPane.selected", BG_ELEVATED);
        UIManager.put("TabbedPane.contentAreaColor", BG_PANEL);
        UIManager.put("ComboBox.background", BG_ELEVATED);
        UIManager.put("ComboBox.foreground", TEXT_PRIMARY);
        UIManager.put("List.background", BG_DARKEST);
        UIManager.put("List.foreground", TEXT_PRIMARY);
        UIManager.put("List.selectionBackground", new Color(48, 86, 122));
        UIManager.put("List.selectionForeground", Color.WHITE);
        UIManager.put("Table.background", BG_DARKEST);
        UIManager.put("Table.foreground", TEXT_PRIMARY);
        UIManager.put("Table.gridColor", GRID_LINE);
        UIManager.put("TableHeader.background", BG_ELEVATED);
        UIManager.put("TableHeader.foreground", TEXT_PRIMARY);
        UIManager.put("ScrollPane.background", BG_DARKEST);
        UIManager.put("Spinner.background", BG_ELEVATED);
        UIManager.put("Spinner.foreground", TEXT_PRIMARY);
        UIManager.put("TextField.background", BG_DARKEST);
        UIManager.put("TextField.foreground", TEXT_PRIMARY);
        UIManager.put("TextField.caretForeground", ACCENT_CYAN);
        UIManager.put("Slider.background", BG_PANEL);
        UIManager.put("CheckBox.background", BG_PANEL);
        UIManager.put("CheckBox.foreground", TEXT_PRIMARY);
        UIManager.put("SplitPane.background", BG_DARKEST);
    }

    public static Border cardBorder(String title) {
        return BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(GRID_LINE, 1),
                title,
                0, 0, FONT_BOLD, TEXT_SECONDARY);
    }

    public static JButton styledButton(String text, Color accent) {
        JButton b = new JButton(text);
        b.setFont(FONT_BOLD);
        b.setForeground(accent != null ? Color.BLACK : TEXT_PRIMARY);
        b.setBackground(accent != null ? accent : BG_ELEVATED);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(accent != null ? accent.darker() : GRID_BEAT_LINE, 1),
                BorderFactory.createEmptyBorder(5, 11, 5, 11)));
        return b;
    }

    public static JToggleButton styledToggle(String text, Color activeColor) {
        JToggleButton b = new JToggleButton(text);
        b.setFont(FONT_BOLD);
        b.setForeground(TEXT_PRIMARY);
        b.setBackground(BG_ELEVATED);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(GRID_BEAT_LINE, 1),
                BorderFactory.createEmptyBorder(4, 9, 4, 9)));
        b.addChangeListener(e -> {
            if (b.isSelected()) {
                b.setBackground(activeColor);
                b.setForeground(Color.BLACK);
            } else {
                b.setBackground(BG_ELEVATED);
                b.setForeground(TEXT_PRIMARY);
            }
        });
        return b;
    }
}
