package willow.music.tracker.editor;

import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Pattern Editor combining a Java2D Piano Roll (click/drag paint, right-click erase,
 * clickable audition keyboard, velocity bars, live playhead) with a Classic Tracker Table view.
 */
public final class PianoRollPanel extends JPanel {

    private static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    private final EditorProjectModel model;
    private final DefaultListModel<String> trackListModel = new DefaultListModel<>();
    private final JList<String> trackList = new JList<>(trackListModel);
    private final JComboBox<String> patternCombo = new JComboBox<>();
    private final JComboBox<String> snapCombo = new JComboBox<>(new String[]{"1/4 拍", "1/8 拍", "1/16 拍", "1/32 拍"});
    private final JToggleButton viewModeToggle = EditorTheme.styledToggle("经典 Tracker 列表视图", EditorTheme.ACCENT_AMBER);

    private final CardLayout centerCards = new CardLayout();
    private final JPanel centerHolder = new JPanel(centerCards);
    private final PianoRollCanvas canvas;
    private final DefaultTableModel trackerTableModel;

    private int selectedTrackIdx = 0;
    private String selectedPatternId;
    private long selectedPatternOriginTick = 0L;
    private boolean updatingCombos = false;

    public PianoRollPanel(EditorProjectModel model) {
        super(new BorderLayout(6, 6));
        this.model = model;
        setBackground(EditorTheme.BG_DARKEST);
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        snapCombo.setSelectedIndex(2); // 1/16 default

        // Top pattern toolbar
        JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        topBar.setBackground(EditorTheme.BG_PANEL);
        topBar.add(new JLabel("当前 Pattern："));
        patternCombo.setPreferredSize(new Dimension(180, 26));
        topBar.add(patternCombo);

        JButton newPatBtn = EditorTheme.styledButton("+ 新建 Pattern", null);
        topBar.add(newPatBtn);

        topBar.add(new JLabel("吸附网格："));
        topBar.add(snapCombo);
        topBar.add(viewModeToggle);

        JLabel hint = new JLabel("  左键点击/拖拽：绘制音符  |  右键：删除音符  |  点击左侧琴键：试听");
        hint.setForeground(EditorTheme.TEXT_SECONDARY);
        topBar.add(hint);
        add(topBar, BorderLayout.NORTH);

        // Left track selector
        trackList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        trackList.setFont(EditorTheme.FONT_UI);
        trackList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
                List<TrackDef> tracks = model.tracks();
                if (index >= 0 && index < tracks.size()) {
                    TrackDef t = tracks.get(index);
                    int busIdx = findBusIndex(t.busName());
                    if (!isSelected) {
                        setForeground(EditorTheme.busColor(busIdx));
                    }
                }
                return this;
            }
        });
        JScrollPane trackScroll = new JScrollPane(trackList);
        trackScroll.setPreferredSize(new Dimension(215, 400));
        trackScroll.setBorder(EditorTheme.cardBorder("音轨列表"));

        // Center: Piano Roll Canvas + Classic Tracker Table
        this.canvas = new PianoRollCanvas();
        JScrollPane canvasScroll = new JScrollPane(canvas);
        canvasScroll.getVerticalScrollBar().setUnitIncrement(20);
        canvasScroll.getHorizontalScrollBar().setUnitIncrement(32);

        this.trackerTableModel = new DefaultTableModel(
                new String[]{"步进 (16分)", "Tick 偏移", "音名", "MIDI 音高", "力度", "时值 (Ticks)"}, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        JTable trackerTable = new JTable(trackerTableModel);
        trackerTable.setFont(EditorTheme.FONT_MONO);
        trackerTable.setRowHeight(22);
        JScrollPane tableScroll = new JScrollPane(trackerTable);

        centerHolder.add(canvasScroll, "PIANO");
        centerHolder.add(tableScroll, "TRACKER");

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, trackScroll, centerHolder);
        split.setDividerLocation(215);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);

        // Listeners
        trackList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingCombos) {
                int idx = trackList.getSelectedIndex();
                if (idx >= 0) {
                    selectedTrackIdx = idx;
                    selectDefaultPatternForTrack(idx);
                    refreshCanvasAndTable();
                }
            }
        });

        patternCombo.addActionListener(e -> {
            if (!updatingCombos && patternCombo.getSelectedItem() != null) {
                selectedPatternId = (String) patternCombo.getSelectedItem();
                updatePatternOrigin();
                refreshCanvasAndTable();
            }
        });

        newPatBtn.addActionListener(e -> {
            String newId = model.createNewPattern(model.ppq() * 4L);
            selectedPatternId = newId;
            refreshFromModel();
        });

        snapCombo.addActionListener(e -> canvas.repaint());

        viewModeToggle.addActionListener(e -> {
            centerCards.show(centerHolder, viewModeToggle.isSelected() ? "TRACKER" : "PIANO");
            refreshCanvasAndTable();
        });

        refreshFromModel();
        // Scroll vertically to middle octave C4 (~MIDI 60)
        canvasScroll.getViewport().setViewPosition(new java.awt.Point(0, 320));
    }

    public void refreshFromModel() {
        updatingCombos = true;
        try {
            trackListModel.clear();
            List<TrackDef> tracks = model.tracks();
            for (TrackDef t : tracks) {
                trackListModel.addElement(String.format("%02d  %s [%s]", t.index(), t.name(), t.busName()));
            }
            if (selectedTrackIdx >= tracks.size()) {
                selectedTrackIdx = Math.max(0, tracks.size() - 1);
            }
            if (!tracks.isEmpty()) {
                trackList.setSelectedIndex(selectedTrackIdx);
            }

            patternCombo.removeAllItems();
            for (String pid : model.patterns().keySet()) {
                patternCombo.addItem(pid);
            }
            if (selectedPatternId == null || !model.patterns().containsKey(selectedPatternId)) {
                selectDefaultPatternForTrack(selectedTrackIdx);
            }
            if (selectedPatternId != null) {
                patternCombo.setSelectedItem(selectedPatternId);
            }
            updatePatternOrigin();
        } finally {
            updatingCombos = false;
        }
        refreshCanvasAndTable();
    }

    public void repaintPlayhead() {
        canvas.repaint();
    }

    private void selectDefaultPatternForTrack(int trackIdx) {
        for (ArrangementEntry ae : model.arrangement()) {
            if (ae.trackIndex() == trackIdx) {
                selectedPatternId = ae.patternId();
                selectedPatternOriginTick = ae.startTick();
                patternCombo.setSelectedItem(selectedPatternId);
                return;
            }
        }
        if (!model.patterns().isEmpty()) {
            selectedPatternId = model.patterns().keySet().iterator().next();
            selectedPatternOriginTick = 0L;
            patternCombo.setSelectedItem(selectedPatternId);
        }
    }

    private void updatePatternOrigin() {
        selectedPatternOriginTick = 0L;
        if (selectedPatternId == null) return;
        for (ArrangementEntry ae : model.arrangement()) {
            if (ae.trackIndex() == selectedTrackIdx && ae.patternId().equals(selectedPatternId)) {
                selectedPatternOriginTick = ae.startTick();
                return;
            }
        }
    }

    private void refreshCanvasAndTable() {
        canvas.updatePreferredSize();
        canvas.repaint();
        trackerTableModel.setRowCount(0);
        if (selectedPatternId == null) return;
        long sixteenth = Math.max(1L, model.ppq() / 4L);
        for (EditorProjectModel.EditableNote n : model.extractNotes(selectedPatternId)) {
            long row = n.startTick() / sixteenth;
            trackerTableModel.addRow(new Object[]{
                    String.format("%03d", row),
                    n.startTick(),
                    midiToName(n.midiNote()),
                    n.midiNote(),
                    String.format("%.2f", n.velocity()),
                    n.durationTicks()
            });
        }
    }

    private long snapTicks() {
        int ppq = model.ppq();
        return switch (snapCombo.getSelectedIndex()) {
            case 0 -> ppq;       // 1/4
            case 1 -> ppq / 2;   // 1/8
            case 3 -> ppq / 8;   // 1/32
            default -> ppq / 4;  // 1/16
        };
    }

    private int findBusIndex(String busName) {
        var buses = model.buses();
        for (int i = 0; i < buses.size(); i++) {
            if (buses.get(i).name().equals(busName)) return i;
        }
        return 0;
    }

    private InstrumentDef currentTrackInstrument() {
        List<TrackDef> tracks = model.tracks();
        if (selectedTrackIdx < 0 || selectedTrackIdx >= tracks.size()) return null;
        return model.instruments().get(tracks.get(selectedTrackIdx).instrumentId());
    }

    private static String midiToName(int midi) {
        int note = midi % 12;
        int oct = (midi / 12) - 1;
        return NOTE_NAMES[note] + oct;
    }

    private static boolean isBlackKey(int midi) {
        int n = midi % 12;
        return n == 1 || n == 3 || n == 6 || n == 8 || n == 10;
    }

    private final class PianoRollCanvas extends JPanel {
        private static final int KEY_WIDTH = 56;
        private static final int RULER_HEIGHT = 24;
        private static final int ROW_HEIGHT = 15;
        private static final int VEL_HEIGHT = 48;
        private static final int MIN_MIDI = 24; // C1
        private static final int MAX_MIDI = 95; // B6
        private static final int NOTE_ROWS = MAX_MIDI - MIN_MIDI + 1;
        private static final double PIXELS_PER_BEAT = 112.0;

        private EditorProjectModel.EditableNote draggingNote = null;

        PianoRollCanvas() {
            setBackground(EditorTheme.BG_DARKEST);
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (selectedPatternId == null) return;
                    Pattern pat = model.patterns().get(selectedPatternId);
                    if (pat == null) return;

                    int midi = yToMidi(e.getY());
                    if (midi < MIN_MIDI || midi > MAX_MIDI) return;

                    // Click on piano keyboard -> audition note!
                    if (e.getX() < KEY_WIDTH) {
                        InstrumentDef inst = currentTrackInstrument();
                        if (inst != null) {
                            model.auditionNotes(inst, new int[]{midi}, 0.45);
                        }
                        return;
                    }

                    long tick = xToTick(e.getX());
                    if (tick < 0 || tick >= pat.lengthTicks()) return;

                    List<EditorProjectModel.EditableNote> notes = new ArrayList<>(model.extractNotes(selectedPatternId));

                    // Right-click -> erase hit note
                    if (e.getButton() == MouseEvent.BUTTON3) {
                        boolean removed = notes.removeIf(n ->
                                n.midiNote() == midi && tick >= n.startTick() && tick <= n.startTick() + n.durationTicks());
                        if (removed) {
                            model.updatePatternNotes(selectedPatternId, pat.lengthTicks(), notes);
                        }
                        return;
                    }

                    // Left-click -> paint snapped note & audition
                    if (e.getButton() == MouseEvent.BUTTON1) {
                        long snap = snapTicks();
                        long snappedTick = (tick / snap) * snap;
                        long dur = Math.min(snap, pat.lengthTicks() - snappedTick);
                        if (dur < 30L) return;

                        // Remove any overlapping identical pitch at same start
                        notes.removeIf(n -> n.midiNote() == midi && n.startTick() == snappedTick);
                        EditorProjectModel.EditableNote added =
                                new EditorProjectModel.EditableNote(snappedTick, dur, midi, 0.82f);
                        notes.add(added);
                        draggingNote = added;
                        model.updatePatternNotes(selectedPatternId, pat.lengthTicks(), notes);

                        InstrumentDef inst = currentTrackInstrument();
                        if (inst != null) {
                            model.auditionNotes(inst, new int[]{midi}, 0.25);
                        }
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (draggingNote == null || selectedPatternId == null) return;
                    Pattern pat = model.patterns().get(selectedPatternId);
                    if (pat == null) return;

                    long snap = snapTicks();
                    long dragTick = xToTick(e.getX());
                    long endTick = ((dragTick / snap) + 1L) * snap;
                    long newDur = Math.max(snap, Math.min(pat.lengthTicks() - draggingNote.startTick(),
                            endTick - draggingNote.startTick()));
                    if (newDur != draggingNote.durationTicks()) {
                        List<EditorProjectModel.EditableNote> notes = new ArrayList<>(model.extractNotes(selectedPatternId));
                        notes.removeIf(n -> n.midiNote() == draggingNote.midiNote()
                                && n.startTick() == draggingNote.startTick());
                        draggingNote = new EditorProjectModel.EditableNote(
                                draggingNote.startTick(), newDur, draggingNote.midiNote(), draggingNote.velocity(),
                                draggingNote.instrumentId(), draggingNote.pitchChanges());
                        notes.add(draggingNote);
                        model.updatePatternNotes(selectedPatternId, pat.lengthTicks(), notes);
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    draggingNote = null;
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        void updatePreferredSize() {
            Pattern pat = selectedPatternId != null ? model.patterns().get(selectedPatternId) : null;
            long lenTicks = pat != null ? pat.lengthTicks() : model.ppq() * 4L;
            double beats = lenTicks / (double) model.ppq();
            int w = KEY_WIDTH + (int) Math.ceil(beats * PIXELS_PER_BEAT) + 40;
            int h = RULER_HEIGHT + NOTE_ROWS * ROW_HEIGHT + VEL_HEIGHT + 8;
            setPreferredSize(new Dimension(Math.max(820, w), h));
            revalidate();
        }

        private int yToMidi(int y) {
            int row = (y - RULER_HEIGHT) / ROW_HEIGHT;
            return MAX_MIDI - row;
        }

        private int midiToY(int midi) {
            return RULER_HEIGHT + (MAX_MIDI - midi) * ROW_HEIGHT;
        }

        private int tickToX(long tick) {
            return KEY_WIDTH + (int) Math.round((tick / (double) model.ppq()) * PIXELS_PER_BEAT);
        }

        private long xToTick(int x) {
            double beats = (x - KEY_WIDTH) / PIXELS_PER_BEAT;
            return Math.round(beats * model.ppq());
        }

        @Override
        protected void paintComponent(Graphics gRaw) {
            super.paintComponent(gRaw);
            Graphics2D g = (Graphics2D) gRaw;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            Pattern pat = selectedPatternId != null ? model.patterns().get(selectedPatternId) : null;
            long lenTicks = pat != null ? pat.lengthTicks() : model.ppq() * 4L;
            int gridHeight = NOTE_ROWS * ROW_HEIGHT;
            int gridEndX = tickToX(lenTicks);

            // 1. Background pitch lanes & piano keyboard
            for (int midi = MIN_MIDI; midi <= MAX_MIDI; midi++) {
                int y = midiToY(midi);
                boolean black = isBlackKey(midi);
                g.setColor(black ? EditorTheme.BG_GRID_DARK : EditorTheme.BG_GRID_LIGHT);
                g.fillRect(KEY_WIDTH, y, gridEndX - KEY_WIDTH, ROW_HEIGHT);
                g.setColor(EditorTheme.GRID_LINE);
                g.drawLine(KEY_WIDTH, y + ROW_HEIGHT, gridEndX, y + ROW_HEIGHT);

                // Piano key on left
                g.setColor(black ? new Color(28, 30, 38) : new Color(216, 222, 232));
                g.fillRect(0, y, KEY_WIDTH - 2, ROW_HEIGHT - 1);
                g.setColor(EditorTheme.BG_DARKEST);
                g.drawRect(0, y, KEY_WIDTH - 2, ROW_HEIGHT - 1);
                if (midi % 12 == 0) {
                    g.setColor(Color.DARK_GRAY);
                    g.setFont(EditorTheme.FONT_MONO.deriveFont(10f));
                    g.drawString(midiToName(midi), 6, y + ROW_HEIGHT - 3);
                }
            }

            // 2. Vertical beat / bar / snap grid lines + top ruler
            g.setColor(EditorTheme.BG_PANEL);
            g.fillRect(0, 0, getWidth(), RULER_HEIGHT);

            long snap = snapTicks();
            long beatTicks = model.ppq();
            long barTicks = beatTicks * 4L;
            for (long t = 0; t <= lenTicks; t += snap) {
                int x = tickToX(t);
                if (t % barTicks == 0) {
                    g.setColor(EditorTheme.GRID_BAR_LINE);
                    g.drawLine(x, 0, x, RULER_HEIGHT + gridHeight + VEL_HEIGHT);
                    g.setColor(EditorTheme.TEXT_PRIMARY);
                    g.setFont(EditorTheme.FONT_BOLD.deriveFont(11f));
                    g.drawString("第 " + (t / barTicks + 1) + " 小节", x + 4, 16);
                } else if (t % beatTicks == 0) {
                    g.setColor(EditorTheme.GRID_BEAT_LINE);
                    g.drawLine(x, RULER_HEIGHT, x, RULER_HEIGHT + gridHeight);
                } else {
                    g.setColor(EditorTheme.GRID_LINE);
                    g.drawLine(x, RULER_HEIGHT, x, RULER_HEIGHT + gridHeight);
                }
            }

            // 3. Velocity lane background
            int velTop = RULER_HEIGHT + gridHeight + 4;
            g.setColor(EditorTheme.BG_PANEL);
            g.fillRect(0, velTop, getWidth(), VEL_HEIGHT);
            g.setColor(EditorTheme.TEXT_SECONDARY);
            g.setFont(EditorTheme.FONT_UI.deriveFont(11f));
            g.drawString("力度", 14, velTop + 26);

            // 4. Notes & velocity bars
            if (pat != null) {
                Color noteColor = EditorTheme.ACCENT_CYAN;
                List<TrackDef> tracks = model.tracks();
                if (selectedTrackIdx >= 0 && selectedTrackIdx < tracks.size()) {
                    noteColor = EditorTheme.busColor(findBusIndex(tracks.get(selectedTrackIdx).busName()));
                }

                for (EditorProjectModel.EditableNote n : model.extractNotes(selectedPatternId)) {
                    int x1 = tickToX(n.startTick());
                    int x2 = Math.max(x1 + 6, tickToX(n.startTick() + n.durationTicks()));
                    int y = midiToY(n.midiNote());

                    g.setColor(noteColor);
                    g.fillRoundRect(x1 + 1, y + 1, x2 - x1 - 2, ROW_HEIGHT - 2, 4, 4);
                    g.setColor(noteColor.brighter());
                    g.drawRoundRect(x1 + 1, y + 1, x2 - x1 - 2, ROW_HEIGHT - 2, 4, 4);

                    if (x2 - x1 > 28) {
                        g.setColor(Color.BLACK);
                        g.setFont(EditorTheme.FONT_MONO.deriveFont(10f));
                        g.drawString(midiToName(n.midiNote()), x1 + 4, y + ROW_HEIGHT - 3);
                    }

                    // Velocity bar
                    int barH = Math.max(2, Math.round(n.velocity() * (VEL_HEIGHT - 8)));
                    g.setColor(noteColor);
                    g.fillRect(x1 + 1, velTop + VEL_HEIGHT - 4 - barH, 6, barH);
                }
            }

            // 5. Live playhead overlay
            long curTick = model.currentTick();
            long relTick = curTick - selectedPatternOriginTick;
            if (lenTicks > 0 && relTick >= 0) {
                long wrapped = relTick % lenTicks;
                int px = tickToX(wrapped);
                g.setColor(EditorTheme.ACCENT_AMBER);
                g.drawLine(px, 0, px, RULER_HEIGHT + gridHeight + VEL_HEIGHT);
                g.fillPolygon(new int[]{px - 5, px + 5, px}, new int[]{0, 0, 8}, 3);
            }
        }
    }
}
