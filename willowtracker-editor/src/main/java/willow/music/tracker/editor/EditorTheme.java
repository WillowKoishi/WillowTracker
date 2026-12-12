package willow.music.tracker.editor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Font;

/**
 * Outrun Synthwave dark pro-audio theme constants using 100% pure Swing (zero external UI dependencies),
 * unified with {@link RetroTrackerStyle} native CJK+Latin typography.
 */
public final class EditorTheme {

    public static final Color BG_DARKEST = RetroTrackerStyle.BG_CRT;
    public static final Color BG_PANEL = RetroTrackerStyle.BG_PANEL;
    public static final Color BG_ELEVATED = RetroTrackerStyle.BG_BUTTON;
    public static final Color BG_GRID_LIGHT = RetroTrackerStyle.BG_ROW_BAR;
    public static final Color BG_GRID_DARK = RetroTrackerStyle.BG_ROW_BEAT;
    public static final Color GRID_LINE = RetroTrackerStyle.GRID_LINE;
    public static final Color GRID_BEAT_LINE = RetroTrackerStyle.GRID_GLOW;
    public static final Color GRID_BAR_LINE = RetroTrackerStyle.BEVEL_LIGHT;

    public static final Color TEXT_PRIMARY = RetroTrackerStyle.TEXT_BRIGHT;
    public static final Color TEXT_SECONDARY = RetroTrackerStyle.TEXT_DIM;
    public static final Color ACCENT_CYAN = RetroTrackerStyle.COL_NOTE;
    public static final Color ACCENT_AMBER = RetroTrackerStyle.COL_INST;
    public static final Color ACCENT_GREEN = RetroTrackerStyle.COL_VOL;
    public static final Color ACCENT_RED = RetroTrackerStyle.COL_ACCENT_RED;
    public static final Color ACCENT_PURPLE = new Color(199, 125, 255);

    public static final Color[] BUS_COLORS = {
            ACCENT_CYAN,   // melody
            ACCENT_PURPLE, // harmony
            ACCENT_AMBER,  // bass
            ACCENT_GREEN,  // modulation
            ACCENT_RED,    // rhythm
            new Color(120, 196, 255)
    };

    public static final Font FONT_UI = RetroTrackerStyle.FONT_UI;
    public static final Font FONT_BOLD = RetroTrackerStyle.FONT_UI_BOLD;
    public static final Font FONT_MONO = RetroTrackerStyle.FONT_MONO_SM;
    public static final Font FONT_TITLE = RetroTrackerStyle.FONT_TITLE;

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
        UIManager.put("Button.font", FONT_BOLD);
        UIManager.put("ToggleButton.font", FONT_BOLD);
        UIManager.put("TabbedPane.background", BG_DARKEST);
        UIManager.put("TabbedPane.foreground", TEXT_PRIMARY);
        UIManager.put("TabbedPane.selected", BG_ELEVATED);
        UIManager.put("TabbedPane.contentAreaColor", BG_PANEL);
        UIManager.put("ComboBox.background", BG_ELEVATED);
        UIManager.put("ComboBox.foreground", TEXT_PRIMARY);
        UIManager.put("ComboBox.font", FONT_UI);
        UIManager.put("List.background", BG_DARKEST);
        UIManager.put("List.foreground", TEXT_PRIMARY);
        UIManager.put("List.font", FONT_UI);
        UIManager.put("List.selectionBackground", RetroTrackerStyle.BG_PLAYHEAD);
        UIManager.put("List.selectionForeground", RetroTrackerStyle.COL_ROW_BAR);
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
                BorderFactory.createLineBorder(GRID_BEAT_LINE, 1),
                title,
                0, 0, FONT_BOLD, ACCENT_CYAN);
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
