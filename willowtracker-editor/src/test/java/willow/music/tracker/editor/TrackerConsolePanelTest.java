package willow.music.tracker.editor;

import org.junit.jupiter.api.Test;

import javax.swing.JList;
import javax.swing.SwingUtilities;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class TrackerConsolePanelTest {

    @Test
    void clickingAnAlreadySelectedOrderSeeksWithoutStartingStoppedPlayback() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                EditorProjectModel model = new EditorProjectModel();
                // Extend length to 64 bars so order 2 (bar 8) exists cleanly in original showcase
                model.addArrangementEntry(0, "flute_4bar", model.ppq() * 4L * 12L, 1);
                TrackerPatternMatrixPanel matrix = new TrackerPatternMatrixPanel(model);
                var callbacks = new TrackerConsolePanel.FileCallbacks() {
                    public void onNewProject() { }
                    public void onLoadOriginal() { }
                    public void onImportMidi() { }
                    public void onOpenWtk() { }
                    public void onSaveWtk() { }
                    public void onExportWav() { }
                };
                TrackerConsolePanel panel = new TrackerConsolePanel(model, matrix, view -> { }, callbacks);
                model.stopPlayback();
                assertFalse(model.isPlaybackRunning());
                Field field = TrackerConsolePanel.class.getDeclaredField("orderList");
                field.setAccessible(true);
                JList<?> list = (JList<?>) field.get(panel);
                list.setSize(196, 180);
                Rectangle cell = list.getCellBounds(2, 2);
                assertNotNull(cell);
                int x = cell.x + 4;
                int y = cell.y + cell.height / 2;
                long target = 2L * model.ppq() * 16L;

                click(list, x, y);
                assertEquals(2, matrix.currentOrder());
                assertEquals(target, model.currentTick());
                assertFalse(model.isPlaybackRunning());

                model.seekToTick(0);
                click(list, x, y);
                assertEquals(target, model.currentTick());
                assertFalse(model.isPlaybackRunning());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private static void click(JList<?> list, int x, int y) {
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, x, y, 1, false, MouseEvent.BUTTON1));
    }
}
