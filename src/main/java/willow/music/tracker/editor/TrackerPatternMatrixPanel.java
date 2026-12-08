package willow.music.tracker.editor;

import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.TrackRuntimeStatus;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;

import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 1990s Classic Tracker (FastTracker II / Impulse Tracker) vertical 64-row multi-channel Pattern Matrix.
 *
 * <p>Features centered scroll-lock playhead during playback, beat/bar phosphor row highlighting,
 * color-coded {@code NOTE INST VOL} cells with chord indicators, clickable channel headers (bus mute),
 * and authentic QWERTY piano-keyboard note entry (Z-M lower octave, Q-U upper octave).
 */
public final class TrackerPatternMatrixPanel extends JPanel {

    private String selectedNoteInstrumentId;

    public void setSelectedNoteInstrumentId(String id) {
        selectedNoteInstrumentId = id;
        fireStatusUpdate();
    }

    public static final int ROWS_PER_ORDER = 64; // 4 bars x 16 sixteenth-notes
    private static final int WAVE_H = 44;        // Dedicated per-track Synthwave CRT oscilloscope strip!
    private static final int TITLE_H = 34;       // Track name + column sub-header
    private static final int HEADER_H = WAVE_H + TITLE_H;
    private static final int ROW_NUM_W = 48;
    private static final int COL_W = 130;
    private static final int ROW_H = 19;
    private static final int COMMAND_H = 100;

    private static final String[] NOTE_NAMES = {
            "C-", "C#", "D-", "D#", "E-", "F-", "F#", "G-", "G#", "A-", "A#", "B-"
    };

    private static final Map<Integer, Integer> QWERTY_PIANO = Map.ofEntries(
            // Lower octave: Z S X D C V G B H N J M (C..B)
            Map.entry(KeyEvent.VK_Z, 0),
            Map.entry(KeyEvent.VK_S, 1),
            Map.entry(KeyEvent.VK_X, 2),
            Map.entry(KeyEvent.VK_D, 3),
            Map.entry(KeyEvent.VK_C, 4),
            Map.entry(KeyEvent.VK_V, 5),
            Map.entry(KeyEvent.VK_G, 6),
            Map.entry(KeyEvent.VK_B, 7),
            Map.entry(KeyEvent.VK_H, 8),
            Map.entry(KeyEvent.VK_N, 9),
            Map.entry(KeyEvent.VK_J, 10),
            Map.entry(KeyEvent.VK_M, 11),
            // Upper octave: Q 2 W 3 E R 5 T 6 Y 7 U I (C+12..C+24)
            Map.entry(KeyEvent.VK_Q, 12),
            Map.entry(KeyEvent.VK_2, 13),
            Map.entry(KeyEvent.VK_W, 14),
            Map.entry(KeyEvent.VK_3, 15),
            Map.entry(KeyEvent.VK_E, 16),
            Map.entry(KeyEvent.VK_R, 17),
            Map.entry(KeyEvent.VK_5, 18),
            Map.entry(KeyEvent.VK_T, 19),
            Map.entry(KeyEvent.VK_6, 20),
            Map.entry(KeyEvent.VK_Y, 21),
            Map.entry(KeyEvent.VK_7, 22),
            Map.entry(KeyEvent.VK_U, 23),
            Map.entry(KeyEvent.VK_I, 24)
    );

    private static final class CellData {
        final List<Integer> midiNotes = new ArrayList<>(4);
        int velocity = 0;
        boolean hasNoteOff = false;
        String activePatternId = null;
        long patternLocalTick = 0L;
    }

    private record CurveTrace(int trackIndex, AutomationCurve.TargetType type, float maxValue, float[] values) { }

    private final EditorProjectModel model;
    private int currentOrder = 0;
    private int cursorRow = 0;
    private int cursorChannel = 0;
    private int editOctave = 4;
    private int editStep = 1;
    private boolean editMode = true;
    private int scrollX = 0;

    private CellData[][] gridCache = new CellData[0][0];
    private List<CurveTrace> curveCache = List.of();
    private final float[] trackWaveScratch = new float[willow.music.tracker.core.WillowTrackerPlayer.TRACK_SCOPE_SIZE];
    private int cachedOrder = -1;
    private int cachedTrackCount = -1;
    private boolean cacheDirty = true;

    private Consumer<String> statusListener;
    private Runnable selectionListener;

    public TrackerPatternMatrixPanel(EditorProjectModel model) {
        this.model = model;
        setBackground(RetroTrackerStyle.BG_CRT);
        setFocusable(true);
        setBorder(RetroTrackerStyle.sunkenBevel());
        setPreferredSize(new Dimension(1260, 480));
        setToolTipText("播放中双击矩阵行跳转");

        model.addListener(() -> {
            cacheDirty = true;
            repaint();
            fireStatusUpdate();
        });

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                int mx = e.getX();
                if (mx < ROW_NUM_W) return;
                int my = e.getY();
                if (my >= getHeight() - COMMAND_H) return;
                int trackCount = model.tracks().size();
                if (trackCount == 0) return;

                int ch = (mx - ROW_NUM_W + scrollX) / COL_W;
                if (ch < 0 || ch >= trackCount) return;

                // Click channel header -> toggle bus mute (right-click solo)
                if (my < HEADER_H) {
                    TrackDef tr = model.tracks().get(ch);
                    int busIdx = findBusIndex(tr.busName());
                    if (busIdx >= 0) {
                        if (e.getButton() == MouseEvent.BUTTON3) {
                            model.setBusSoloed(busIdx, !model.isBusSoloed(busIdx), 500.0f);
                        } else {
                            model.setBusMuted(busIdx, !model.isBusMuted(busIdx), 500.0f);
                        }
                        repaint();
                        if (selectionListener != null) selectionListener.run();
                    }
                    return;
                }

                // Click grid row -> move cursor to exact row & channel
                int centerRow = getDisplayCenterRow();
                int centerY = HEADER_H + Math.max(0, getHeight() - HEADER_H - COMMAND_H) / 2;
                int rowOffset = Math.round((my - centerY) / (float) ROW_H);
                int targetRow = Math.max(0, Math.min(ROWS_PER_ORDER - 1, centerRow + rowOffset));

                cursorChannel = ch;
                cursorRow = targetRow;
                if (model.isPlaybackRunning() && e.getClickCount() >= 2) {
                    long stepTicks = Math.max(1L, model.ppq() / 4L);
                    long targetTick = (currentOrder * (long) ROWS_PER_ORDER + cursorRow) * stepTicks;
                    model.seekToTick(targetTick);
                }
                repaint();
                fireStatusUpdate();
                if (selectionListener != null) selectionListener.run();
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                if (e.isShiftDown()) {
                    int maxScrollX = Math.max(0, model.tracks().size() * COL_W - (getWidth() - ROW_NUM_W - 8));
                    scrollX = Math.max(0, Math.min(maxScrollX, scrollX + e.getWheelRotation() * 48));
                } else {
                    int nextRow = cursorRow + e.getWheelRotation() * 2;
                    moveCursorVertical(nextRow - cursorRow);
                }
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseWheelListener(mouse);

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                handleKeyPressed(e);
            }
        });
    }

    public void setStatusListener(Consumer<String> listener) {
        this.statusListener = listener;
        fireStatusUpdate();
    }

    public void setSelectionListener(Runnable listener) {
        this.selectionListener = listener;
    }

    public int currentOrder() { return currentOrder; }
    public int cursorRow() { return cursorRow; }
    public int cursorChannel() { return cursorChannel; }
    public int editOctave() { return editOctave; }
    public int editStep() { return editStep; }
    public boolean isEditMode() { return editMode; }

    public int totalOrders() {
        long barTicks = model.ppq() * 4L;
        long orderTicks = barTicks * 4L;
        return Math.max(1, (int) ((model.lengthTicks() + orderTicks - 1L) / orderTicks));
    }

    public void setCurrentOrder(int order, boolean seekIfPlaying) {
        int clamped = Math.max(0, Math.min(totalOrders() - 1, order));
        this.currentOrder = clamped;
        this.cursorRow = 0;
        this.cacheDirty = true;
        if (seekIfPlaying) {
            long orderTicks = model.ppq() * 16L;
            model.seekToTick(clamped * orderTicks);
        }
        repaint();
        fireStatusUpdate();
        if (selectionListener != null) selectionListener.run();
    }

    public void setCursorChannel(int ch) {
        if (ch >= 0 && ch < model.tracks().size()) {
            this.cursorChannel = ch;
            ensureChannelVisible(ch);
            repaint();
            fireStatusUpdate();
        }
    }

    public void setEditOctave(int oct) {
        this.editOctave = Math.max(1, Math.min(7, oct));
        fireStatusUpdate();
    }

    public void setEditStep(int step) {
        this.editStep = Math.max(0, Math.min(8, step));
        fireStatusUpdate();
    }

    public void setEditMode(boolean enabled) {
        this.editMode = enabled;
        repaint();
        fireStatusUpdate();
    }

    public void invalidateCache() {
        this.cacheDirty = true;
        repaint();
    }

    /**
     * Synchronizes view order & active row when real-time playback advances across the song.
     */
    public void syncPlayheadFromModel() {
        if (!model.isPlaybackRunning()) return;
        long stepTicks = Math.max(1L, model.ppq() / 4L);
        long globalRow = model.currentTick() / stepTicks;
        int playOrder = (int) Math.min(totalOrders() - 1, Math.max(0L, globalRow / ROWS_PER_ORDER));
        int playRow = (int) (globalRow % ROWS_PER_ORDER);
        if (playOrder != currentOrder) {
            currentOrder = playOrder;
            cacheDirty = true;
            if (selectionListener != null) selectionListener.run();
        }
        cursorRow = playRow;
        repaint();
    }

    private int getDisplayCenterRow() {
        return cursorRow;
    }

    private void handleKeyPressed(KeyEvent e) {
        int code = e.getKeyCode();
        int trackCount = model.tracks().size();
        if (trackCount == 0) return;

        switch (code) {
            case KeyEvent.VK_UP -> { moveCursorVertical(-1); e.consume(); return; }
            case KeyEvent.VK_DOWN -> { moveCursorVertical(1); e.consume(); return; }
            case KeyEvent.VK_PAGE_UP -> { moveCursorVertical(-16); e.consume(); return; }
            case KeyEvent.VK_PAGE_DOWN -> { moveCursorVertical(16); e.consume(); return; }
            case KeyEvent.VK_HOME -> { cursorRow = 0; repaint(); fireStatusUpdate(); e.consume(); return; }
            case KeyEvent.VK_END -> { cursorRow = ROWS_PER_ORDER - 1; repaint(); fireStatusUpdate(); e.consume(); return; }
            case KeyEvent.VK_LEFT -> {
                cursorChannel = (cursorChannel - 1 + trackCount) % trackCount;
                ensureChannelVisible(cursorChannel);
                repaint(); fireStatusUpdate();
                if (selectionListener != null) selectionListener.run();
                e.consume(); return;
            }
            case KeyEvent.VK_RIGHT, KeyEvent.VK_TAB -> {
                int dir = (code == KeyEvent.VK_TAB && e.isShiftDown()) ? -1 : 1;
                cursorChannel = (cursorChannel + dir + trackCount) % trackCount;
                ensureChannelVisible(cursorChannel);
                repaint(); fireStatusUpdate();
                if (selectionListener != null) selectionListener.run();
                e.consume(); return;
            }
            case KeyEvent.VK_OPEN_BRACKET -> {
                setEditOctave(editOctave - 1);
                if (selectionListener != null) selectionListener.run();
                e.consume(); return;
            }
            case KeyEvent.VK_CLOSE_BRACKET -> {
                setEditOctave(editOctave + 1);
                if (selectionListener != null) selectionListener.run();
                e.consume(); return;
            }
            case KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE -> {
                if (editMode) {
                    clearNoteAtCursor();
                    moveCursorVertical(editStep);
                }
                e.consume(); return;
            }
            default -> {
                // Check QWERTY tracker piano key mapping
                Integer semi = QWERTY_PIANO.get(code);
                if (semi != null && !e.isControlDown() && !e.isMetaDown() && !e.isAltDown()) {
                    int midi = Math.max(12, Math.min(108, (editOctave + 1) * 12 + semi));
                    TrackDef tr = model.tracks().get(cursorChannel);
                    InstrumentDef inst = selectedNoteInstrumentId == null ? model.instruments().get(tr.instrumentId())
                            : model.instruments().getOrDefault(selectedNoteInstrumentId, model.instruments().get(tr.instrumentId()));
                    model.auditionNotes(inst, new int[]{midi}, 0.28);
                    if (editMode && !model.isPlaybackRunning()) {
                        writeNoteAtCursor(midi, 0.85f);
                        moveCursorVertical(editStep);
                    }
                    e.consume();
                }
            }
        }
    }

    private void moveCursorVertical(int delta) {
        int next = cursorRow + delta;
        if (next < 0) {
            if (currentOrder > 0) {
                currentOrder--;
                cursorRow = ROWS_PER_ORDER + next;
                cacheDirty = true;
                if (selectionListener != null) selectionListener.run();
            } else {
                cursorRow = 0;
            }
        } else if (next >= ROWS_PER_ORDER) {
            if (currentOrder < totalOrders() - 1) {
                currentOrder++;
                cursorRow = next - ROWS_PER_ORDER;
                cacheDirty = true;
                if (selectionListener != null) selectionListener.run();
            } else {
                cursorRow = ROWS_PER_ORDER - 1;
            }
        } else {
            cursorRow = next;
        }
        repaint();
        fireStatusUpdate();
    }

    private void ensureChannelVisible(int ch) {
        int colLeft = ch * COL_W;
        int colRight = colLeft + COL_W;
        int viewW = Math.max(COL_W, getWidth() - ROW_NUM_W);
        if (colLeft < scrollX) {
            scrollX = colLeft;
        } else if (colRight > scrollX + viewW) {
            scrollX = colRight - viewW;
        }
    }

    private void writeNoteAtCursor(int midiNote, float velocity) {
        rebuildCacheIfNeeded();
        if (cursorChannel >= gridCache.length || cursorRow >= ROWS_PER_ORDER) return;
        CellData cell = gridCache[cursorChannel][cursorRow];
        long stepTicks = Math.max(1L, model.ppq() / 4L);

        String patId = cell.activePatternId;
        long localTick = cell.patternLocalTick;
        if (patId == null) {
            // Create and place a fresh 4-bar pattern on this track for this order!
            long orderTicks = ROWS_PER_ORDER * stepTicks;
            patId = model.createNewPattern(orderTicks);
            model.addArrangementEntry(cursorChannel, patId, currentOrder * orderTicks, 1);
            localTick = cursorRow * stepTicks;
        }
        Pattern pat = model.patterns().get(patId);
        if (pat == null) return;

        List<EditorProjectModel.EditableNote> notes = new ArrayList<>(model.extractNotes(patId));
        long targetTick = localTick;
        notes.removeIf(n -> Math.abs(n.startTick() - targetTick) < stepTicks / 2);
        long dur = Math.min(stepTicks * 2L, pat.lengthTicks() - targetTick);
        String instrumentId = selectedNoteInstrumentId != null && model.instruments().containsKey(selectedNoteInstrumentId) ? selectedNoteInstrumentId : null;
        notes.add(new EditorProjectModel.EditableNote(targetTick, Math.max(60L, dur), midiNote, velocity, instrumentId));
        model.updatePatternNotes(patId, pat.lengthTicks(), notes);
        cacheDirty = true;
        repaint();
        fireStatusUpdate();
    }

    private void clearNoteAtCursor() {
        rebuildCacheIfNeeded();
        if (cursorChannel >= gridCache.length || cursorRow >= ROWS_PER_ORDER) return;
        CellData cell = gridCache[cursorChannel][cursorRow];
        if (cell.activePatternId == null) return;
        Pattern pat = model.patterns().get(cell.activePatternId);
        if (pat == null) return;

        long stepTicks = Math.max(1L, model.ppq() / 4L);
        long targetTick = cell.patternLocalTick;
        List<EditorProjectModel.EditableNote> notes = new ArrayList<>(model.extractNotes(cell.activePatternId));
        boolean removed = notes.removeIf(n -> Math.abs(n.startTick() - targetTick) < stepTicks / 2);
        if (removed) {
            model.updatePatternNotes(cell.activePatternId, pat.lengthTicks(), notes);
            cacheDirty = true;
            repaint();
            fireStatusUpdate();
        }
    }

    private void rebuildCacheIfNeeded() {
        int trackCount = model.tracks().size();
        if (!cacheDirty && cachedOrder == currentOrder && cachedTrackCount == trackCount) {
            return;
        }
        cachedOrder = currentOrder;
        cachedTrackCount = trackCount;
        cacheDirty = false;

        gridCache = new CellData[trackCount][ROWS_PER_ORDER];
        for (int c = 0; c < trackCount; c++) {
            for (int r = 0; r < ROWS_PER_ORDER; r++) {
                gridCache[c][r] = new CellData();
            }
        }

        long stepTicks = Math.max(1L, model.ppq() / 4L);
        long orderStartTick = currentOrder * (long) ROWS_PER_ORDER * stepTicks;
        long orderEndTick = orderStartTick + ROWS_PER_ORDER * stepTicks;

        List<CurveTrace> traces = new ArrayList<>();
        for (AutomationCurve curve : model.automations()) {
            if (curve.targetType() != AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ
                    && curve.targetType() != AutomationCurve.TargetType.TRACK_GAIN) continue;
            if (curve.targetIndex() >= trackCount) continue;
            float maxValue = 0;
            for (AutomationCurve.Point point : curve.points()) maxValue = Math.max(maxValue, point.value());
            if (maxValue == 0) continue;
            float[] values = new float[ROWS_PER_ORDER];
            for (int r = 0; r < ROWS_PER_ORDER; r++) {
                values[r] = curve.evaluateAtTick(orderStartTick + r * stepTicks);
            }
            traces.add(new CurveTrace(curve.targetIndex(), curve.targetType(), maxValue, values));
        }
        curveCache = List.copyOf(traces);

        for (ArrangementEntry entry : model.arrangement()) {
            int ch = entry.trackIndex();
            if (ch < 0 || ch >= trackCount) continue;
            Pattern pat = model.patterns().get(entry.patternId());
            if (pat == null || pat.lengthTicks() <= 0) continue;

            long entryStart = entry.startTick();
            long entryEnd = entryStart + pat.lengthTicks() * entry.repeatCount();
            if (entryEnd <= orderStartTick || entryStart >= orderEndTick) continue;

            // Mark pattern ownership for cells in this order
            for (int r = 0; r < ROWS_PER_ORDER; r++) {
                long rowTick = orderStartTick + r * stepTicks;
                if (rowTick >= entryStart && rowTick < entryEnd) {
                    gridCache[ch][r].activePatternId = entry.patternId();
                    gridCache[ch][r].patternLocalTick = (rowTick - entryStart) % pat.lengthTicks();
                }
            }

            List<EditorProjectModel.EditableNote> notes = model.extractNotes(entry.patternId());
            for (int rep = 0; rep < entry.repeatCount(); rep++) {
                long repBase = entryStart + rep * pat.lengthTicks();
                if (repBase + pat.lengthTicks() <= orderStartTick || repBase >= orderEndTick) continue;
                for (EditorProjectModel.EditableNote n : notes) {
                    long absStart = repBase + n.startTick();
                    if (absStart >= orderStartTick && absStart < orderEndTick) {
                        int r = (int) Math.round((absStart - orderStartTick) / (double) stepTicks);
                        if (r >= 0 && r < ROWS_PER_ORDER) {
                            CellData cell = gridCache[ch][r];
                            cell.midiNotes.add(n.midiNote());
                            cell.velocity = Math.max(cell.velocity, Math.round(n.velocity() * 99.0f));
                        }
                    }
                    long absEnd = absStart + n.durationTicks();
                    if (absEnd >= orderStartTick && absEnd < orderEndTick && n.durationTicks() >= stepTicks * 2) {
                        int rEnd = (int) Math.round((absEnd - orderStartTick) / (double) stepTicks);
                        if (rEnd >= 0 && rEnd < ROWS_PER_ORDER && gridCache[ch][rEnd].midiNotes.isEmpty()) {
                            gridCache[ch][rEnd].hasNoteOff = true;
                        }
                    }
                }
            }
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        rebuildCacheIfNeeded();

        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();
        List<TrackDef> tracks = model.tracks();
        int trackCount = tracks.size();

        // CRT background
        g2.setColor(RetroTrackerStyle.BG_CRT);
        g2.fillRect(0, 0, w, h);

        int centerRow = getDisplayCenterRow();
        int gridBottom = Math.max(HEADER_H, h - COMMAND_H);
        int centerY = HEADER_H + (gridBottom - HEADER_H) / 2;

        // 1. Paint visible row backgrounds, then automation behind the cell text.
        g2.setFont(RetroTrackerStyle.FONT_MONO);
        FontMetrics fm = g2.getFontMetrics();
        int textYOff = (ROW_H + fm.getAscent() - fm.getDescent()) / 2;

        for (int r = 0; r < ROWS_PER_ORDER; r++) {
            int y = centerY + (r - centerRow) * ROW_H - ROW_H / 2;
            if (y + ROW_H < HEADER_H || y >= gridBottom) continue;

            boolean isCursorRow = (r == cursorRow);
            if (isCursorRow) {
                g2.setColor(model.isPlaybackRunning()
                        ? RetroTrackerStyle.BG_PLAYHEAD
                        : (editMode ? new Color(56, 30, 42) : RetroTrackerStyle.BG_PLAYHEAD));
            } else if (r % 16 == 0) {
                g2.setColor(RetroTrackerStyle.BG_ROW_BAR);
            } else if (r % 4 == 0) {
                g2.setColor(RetroTrackerStyle.BG_ROW_BEAT);
            } else {
                g2.setColor(RetroTrackerStyle.BG_CRT);
            }
            g2.fillRect(0, y, w, ROW_H);
        }

        paintAutomationCurves(g2, centerY, gridBottom, w);

        for (int r = 0; r < ROWS_PER_ORDER; r++) {
            int y = centerY + (r - centerRow) * ROW_H - ROW_H / 2;
            if (y + ROW_H < HEADER_H || y >= gridBottom) continue;
            boolean isCursorRow = r == cursorRow;

            // Center playhead bright phosphor scanlines
            if (isCursorRow) {
                g2.setColor(model.isPlaybackRunning() ? RetroTrackerStyle.COL_NOTE : (editMode ? RetroTrackerStyle.COL_ACCENT_RED : RetroTrackerStyle.COL_INST));
                g2.drawLine(0, y, w, y);
                g2.drawLine(0, y + ROW_H - 1, w, y + ROW_H - 1);
            }

            // Row number (hex 00..3F — iconic 90s Tracker style!)
            g2.setColor(r % 16 == 0 ? RetroTrackerStyle.COL_ROW_BAR : RetroTrackerStyle.COL_ROW_NUM);
            g2.drawString(String.format("%02X", r), 12, y + textYOff);

            // Channel cells
            for (int ch = 0; ch < trackCount; ch++) {
                int x = ROW_NUM_W + ch * COL_W - scrollX;
                if (x + COL_W < ROW_NUM_W || x > w) continue;

                // Active cell highlight box
                if (isCursorRow && ch == cursorChannel) {
                    g2.setColor(editMode && !model.isPlaybackRunning()
                            ? RetroTrackerStyle.BG_CURSOR_REC
                            : RetroTrackerStyle.BG_CURSOR_NAV);
                    g2.fillRect(x + 1, y + 1, COL_W - 2, ROW_H - 2);
                }

                // Dim muted bus channels visually
                int busIdx = findBusIndex(tracks.get(ch).busName());
                boolean muted = busIdx >= 0 && model.isBusMuted(busIdx);

                CellData cell = gridCache[ch][r];
                if (!cell.midiNotes.isEmpty()) {
                    // Show highest note cleanly (plus +N suffix if chord!)
                    int topMidi = cell.midiNotes.get(cell.midiNotes.size() - 1);
                    String noteStr = formatMidiNote(topMidi);
                    String extra = cell.midiNotes.size() > 1 ? ("+" + (cell.midiNotes.size() - 1)) : "  ";
                    String instStr = String.format("%02X", ch + 1);
                    String volStr = String.format("%02d", Math.min(99, cell.velocity));

                    g2.setColor(muted ? RetroTrackerStyle.TEXT_EMPTY : RetroTrackerStyle.COL_NOTE);
                    g2.drawString(noteStr, x + 7, y + textYOff);
                    if (cell.midiNotes.size() > 1) {
                        g2.setColor(muted ? RetroTrackerStyle.TEXT_EMPTY : RetroTrackerStyle.COL_ROW_BAR);
                        g2.drawString(extra, x + 35, y + textYOff);
                    }
                    g2.setColor(muted ? RetroTrackerStyle.TEXT_EMPTY : RetroTrackerStyle.COL_INST);
                    g2.drawString(instStr, x + 60, y + textYOff);
                    g2.setColor(muted ? RetroTrackerStyle.TEXT_EMPTY : RetroTrackerStyle.COL_VOL);
                    g2.drawString(volStr, x + 88, y + textYOff);
                } else if (cell.hasNoteOff) {
                    g2.setColor(muted ? RetroTrackerStyle.TEXT_EMPTY : RetroTrackerStyle.COL_NOTE_OFF);
                    g2.drawString("===", x + 7, y + textYOff);
                    g2.setColor(RetroTrackerStyle.TEXT_EMPTY);
                    g2.drawString("..  ..", x + 60, y + textYOff);
                } else {
                    g2.setColor(RetroTrackerStyle.TEXT_EMPTY);
                    g2.drawString("...   ..  ..", x + 7, y + textYOff);
                }

                // Vertical channel divider
                g2.setColor(RetroTrackerStyle.GRID_LINE);
                g2.drawLine(x, HEADER_H, x, h);
            }
        }

        // 2. Paint Per-Track Synthwave CRT Waveform Strip (y = 0..WAVE_H) + Channel Header Bar (y = WAVE_H..HEADER_H)
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(RetroTrackerStyle.BG_CHASSIS);
        g2.fillRect(0, 0, w, WAVE_H);
        g2.setColor(RetroTrackerStyle.BG_PANEL);
        g2.fillRect(0, WAVE_H, w, TITLE_H);
        g2.setColor(RetroTrackerStyle.BEVEL_LIGHT);
        g2.drawLine(0, 0, w, 0);
        g2.setColor(RetroTrackerStyle.GRID_GLOW);
        g2.drawLine(0, WAVE_H - 1, w, WAVE_H - 1);
        g2.setColor(RetroTrackerStyle.BEVEL_DARK);
        g2.drawLine(0, HEADER_H - 1, w, HEADER_H - 1);

        // Leftmost gutter above "行号": Synthwave CRT "音轨/波形" badge
        g2.setColor(RetroTrackerStyle.BG_CRT);
        g2.fillRect(2, 3, ROW_NUM_W - 4, WAVE_H - 6);
        g2.setColor(RetroTrackerStyle.GRID_LINE);
        g2.drawRect(2, 3, ROW_NUM_W - 5, WAVE_H - 7);
        g2.setFont(RetroTrackerStyle.FONT_UI_MICRO);
        g2.setColor(RetroTrackerStyle.COL_NOTE);
        g2.drawString("音轨", 12, 19);
        g2.setColor(RetroTrackerStyle.COL_NOTE_OFF);
        g2.drawString("波形", 12, 33);

        g2.setFont(RetroTrackerStyle.FONT_UI_SMALL);
        g2.setColor(RetroTrackerStyle.COL_ROW_BAR);
        g2.drawString("行号", 11, WAVE_H + 22);

        for (int ch = 0; ch < trackCount; ch++) {
            int x = ROW_NUM_W + ch * COL_W - scrollX;
            if (x + COL_W < ROW_NUM_W || x > w) continue;

            TrackDef tr = tracks.get(ch);
            Color busCol = RetroTrackerStyle.busColor(tr.busName());
            int busIdx = findBusIndex(tr.busName());
            boolean muted = busIdx >= 0 && model.isBusMuted(busIdx);

            // --- A) Per-Track Real-Time Synthwave CRT Mini-Waveform Oscilloscope (y = 0..WAVE_H) ---
            int sx = x + 3;
            int sy = 3;
            int sw = COL_W - 6;
            int sh = WAVE_H - 6;
            g2.setColor(RetroTrackerStyle.BG_CRT);
            g2.fillRect(sx, sy, sw, sh);

            // Subtle Synthwave violet scope grid & center zero-axis
            int cy = sy + sh / 2;
            g2.setColor(new Color(32, 16, 58));
            g2.drawLine(sx + 1, cy, sx + sw - 2, cy);
            g2.drawLine(sx + sw / 3, sy + 1, sx + sw / 3, sy + sh - 2);
            g2.drawLine(sx + (sw * 2) / 3, sy + 1, sx + (sw * 2) / 3, sy + sh - 2);

            float peak = model.copyTrackWaveformSnapshot(ch, trackWaveScratch);
            // Smooth visual auto-gain so drums, bass, flute, and quiet hi-hats all draw vivid crisp waves
            float visGain = (peak > 0.002f) ? Math.min(3.8f, 0.85f / Math.max(0.22f, peak)) : 1.0f;
            Color traceCol = muted ? RetroTrackerStyle.TEXT_EMPTY : busCol;
            Color glowCol = new Color(traceCol.getRed(), traceCol.getGreen(), traceCol.getBlue(), muted ? 30 : 80);

            int traceW = sw - 9; // leave 6 px on right for live mini LED peak bar
            int nPts = trackWaveScratch.length;
            float ampPx = (sh * 0.42f);
            for (int pass = 0; pass < 2; pass++) {
                g2.setStroke(new BasicStroke(pass == 0 ? 2.6f : 1.25f));
                g2.setColor(pass == 0 ? glowCol : traceCol);
                int prevX = sx + 2;
                int prevY = cy - Math.round(Math.max(-1.0f, Math.min(1.0f, trackWaveScratch[0] * visGain)) * ampPx);
                for (int i = 1; i < nPts; i += 2) {
                    int px = sx + 2 + (i * traceW) / (nPts - 1);
                    int py = cy - Math.round(Math.max(-1.0f, Math.min(1.0f, trackWaveScratch[i] * visGain)) * ampPx);
                    g2.drawLine(prevX, prevY, px, py);
                    prevX = px;
                    prevY = py;
                }
            }
            g2.setStroke(new BasicStroke(1.0f));

            // Mini live vertical peak LED meter on right edge of each track's oscilloscope
            int ledX = sx + sw - 5;
            int ledMaxH = sh - 4;
            int ledH = muted ? 0 : Math.min(ledMaxH, Math.round(Math.min(1.0f, peak * 1.6f) * ledMaxH));
            g2.setColor(new Color(26, 14, 48));
            g2.fillRect(ledX, sy + 2, 3, ledMaxH);
            if (ledH > 0) {
                g2.setColor(traceCol);
                g2.fillRect(ledX, sy + 2 + (ledMaxH - ledH), 3, ledH);
            }

            // Scope recessed neon bezel
            g2.setColor(ch == cursorChannel ? busCol : RetroTrackerStyle.GRID_LINE);
            g2.drawRect(sx, sy, sw - 1, sh - 1);

            // --- B) Track Title & Sub-Column Header (y = WAVE_H..HEADER_H) ---
            // Top bus neon accent strip
            g2.setColor(muted ? RetroTrackerStyle.TEXT_EMPTY : busCol);
            g2.fillRect(x + 2, WAVE_H + 1, COL_W - 4, 3);

            // Beveled channel header cell
            g2.setColor(ch == cursorChannel ? RetroTrackerStyle.BG_PLAYHEAD : RetroTrackerStyle.BG_PANEL);
            g2.fillRect(x + 1, WAVE_H + 4, COL_W - 2, TITLE_H - 5);
            g2.setColor(RetroTrackerStyle.BEVEL_DARK);
            g2.drawLine(x, 0, x, HEADER_H);

            g2.setFont(RetroTrackerStyle.FONT_UI_BOLD);
            g2.setColor(muted ? RetroTrackerStyle.TEXT_EMPTY : RetroTrackerStyle.TEXT_BRIGHT);
            String rawTitle = String.format("%02d %s", ch + 1, conciseTrackTitle(tr.name()));
            String fittedTitle = fitText(g2.getFontMetrics(), rawTitle, COL_W - 10);
            g2.drawString(fittedTitle, x + 5, WAVE_H + 18);

            g2.setFont(RetroTrackerStyle.FONT_UI_MICRO);
            g2.setColor(muted ? RetroTrackerStyle.COL_ACCENT_RED : RetroTrackerStyle.TEXT_DIM);
            g2.drawString(muted ? "[总线已静音]" : "音高   器   力", x + 6, WAVE_H + 30);
        }

        // Fixed footer follows the same horizontal scrolling as its track, never the pattern rows.
        g2.setColor(RetroTrackerStyle.BG_PANEL);
        g2.fillRect(0, gridBottom, w, h - gridBottom);
        g2.setFont(RetroTrackerStyle.FONT_UI_MICRO);
        g2.setColor(RetroTrackerStyle.TEXT_DIM);
        g2.drawString("执行", 10, gridBottom + 19);
        for (int ch = 0; ch < trackCount; ch++) {
            int x = ROW_NUM_W + ch * COL_W - scrollX;
            if (x + COL_W < ROW_NUM_W || x >= w) continue;
            Graphics2D footer = (Graphics2D) g2.create();
            int footerLeft=Math.max(ROW_NUM_W,x+1);
            footer.clipRect(footerLeft,gridBottom,Math.max(0,Math.min(w,x+COL_W-1)-footerLeft),COMMAND_H);
            TrackRuntimeStatus st = model.trackRuntimeStatus(ch);
            Color color = RetroTrackerStyle.busColor(tracks.get(ch).busName());
            footer.setColor(color);
            footer.drawRect(x + 2, gridBottom + 2, COL_W - 5, COMMAND_H - 5);
            footer.drawString("当前轨道指令", x + 7, gridBottom + 17);
            String state = !st.playing() ? "暂停 / 停止" : st.activeVoices() == 0 ? "等待音符"
                    : st.activeVoices() == st.releasingVoices() ? "执行包络释放" : "执行合成 / 延音";
            footer.setColor(RetroTrackerStyle.TEXT_BRIGHT);
            footer.drawString(state, x + 7, gridBottom + 34);
            String command = switch (st.lastCommand()) {
                case TrackRuntimeStatus.NOTE_ON -> "ON " + formatMidiNote(st.midiNote()) + " M" + st.midiNote();
                case TrackRuntimeStatus.NOTE_OFF -> "OFF " + formatMidiNote(st.midiNote()) + " M" + st.midiNote();
                default -> "尚无音符指令";
            };
            footer.drawString(command, x + 7, gridBottom + 50);
            footer.drawString("复音 " + st.activeVoices() + " 释 " + st.releasingVoices()
                    + " 力 " + st.velocityPercent(), x + 7, gridBottom + 66);
            footer.setColor(RetroTrackerStyle.TEXT_DIM);
            footer.drawString(st.cutoffHz() > 0 ? "目标 " + st.cutoffHz() + " Hz" : "合成 / 包络", x + 7, gridBottom + 82);
            footer.dispose();
        }
        g2.dispose();
    }

    private void paintAutomationCurves(Graphics2D g2, int centerY, int gridBottom, int width) {
        Graphics2D curves = (Graphics2D) g2.create();
        curves.clipRect(ROW_NUM_W, HEADER_H, width - ROW_NUM_W, gridBottom - HEADER_H);
        curves.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        curves.setStroke(new BasicStroke(2.0f));
        for (CurveTrace trace : curveCache) {
            int left = ROW_NUM_W + trace.trackIndex() * COL_W - scrollX + 3;
            if (left + COL_W < ROW_NUM_W || left > width) continue;
            curves.setColor(trace.type() == AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ
                    ? new Color(255, 46, 80, 150) : new Color(255, 184, 48, 135));
            float[] values = trace.values();
            int x0 = left + Math.round(values[0] / trace.maxValue() * (COL_W - 6));
            int y0 = centerY - cursorRow * ROW_H;
            for (int r = 1; r < ROWS_PER_ORDER; r++) {
                int x1 = left + Math.round(values[r] / trace.maxValue() * (COL_W - 6));
                int y1 = y0 + ROW_H;
                curves.drawLine(x0, y0, x1, y1);
                x0 = x1;
                y0 = y1;
            }
        }
        curves.dispose();
    }

    private void fireStatusUpdate() {
        if (statusListener == null || model.tracks().isEmpty()) return;
        rebuildCacheIfNeeded();
        int ch = Math.min(cursorChannel, model.tracks().size() - 1);
        TrackDef tr = model.tracks().get(ch);
        int globalBar = currentOrder * 4 + (cursorRow / 16) + 1;
        int beat = (cursorRow % 16) / 4 + 1;
        int sub = (cursorRow % 4) + 1;

        StringBuilder noteDesc = new StringBuilder("空行");
        if (ch < gridCache.length && cursorRow < ROWS_PER_ORDER) {
            CellData c = gridCache[ch][cursorRow];
            if (!c.midiNotes.isEmpty()) {
                noteDesc.setLength(0);
                for (int i = 0; i < c.midiNotes.size(); i++) {
                    if (i > 0) noteDesc.append(' ');
                    noteDesc.append(formatMidiNote(c.midiNotes.get(i)));
                }
                noteDesc.append(" (力度 ").append(c.velocity).append("%)");
            } else if (c.hasNoteOff) {
                noteDesc.setLength(0);
                noteDesc.append("=== 止音");
            }
        }

        String msg = String.format(
                "序列 %02X | 小节 %03d:%d.%d | 通道 %02d %s [%s] | 当前格: %s | 八度:%d 步进:%d | %s",
                currentOrder, globalBar, beat, sub, ch + 1, tr.name(),
                RetroTrackerStyle.busNameZh(tr.busName()), noteDesc, editOctave, editStep,
                editMode ? "● 录入开启 (Z-M / Q-U 弹奏写入)" : "仅浏览模式");
        statusListener.accept(msg);
    }

    private int findBusIndex(String busName) {
        var buses = model.buses();
        for (int i = 0; i < buses.size(); i++) {
            if (buses.get(i).name().equals(busName)) return i;
        }
        return -1;
    }

    public static String formatMidiNote(int midi) {
        int m = Math.max(0, Math.min(127, midi));
        return NOTE_NAMES[m % 12] + ((m / 12) - 1);
    }

    private static String conciseTrackTitle(String name) {
        if (name == null) return "";
        // Strip redundant trailing English suffixes already shown in Instrument Rack so full Chinese title fits crisply
        String s = name.replace(" Closed Hat", "")
                .replace(" Open Hat", "")
                .replace(" Kick", "")
                .replace(" Snare", "")
                .replace(" Aux", "")
                .trim();
        return s;
    }

    private static String fitText(FontMetrics fm, String text, int maxPx) {
        if (fm.stringWidth(text) <= maxPx) {
            return text;
        }
        int len = text.length();
        while (len > 1 && fm.stringWidth(text.substring(0, len)) > maxPx) {
            len--;
        }
        return text.substring(0, len);
    }
}
