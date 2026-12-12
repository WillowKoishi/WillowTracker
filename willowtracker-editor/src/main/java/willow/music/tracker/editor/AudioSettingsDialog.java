package willow.music.tracker.editor;

import willow.music.tracker.adapter.JavaSoundRealtimeAdapter;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/** Host-side configuration and percentile report. No UI work runs on either audio worker. */
final class AudioSettingsDialog {
    private AudioSettingsDialog() { }
    static void show(Component parent, EditorProjectModel model) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(parent), "音频输出与性能报告", Dialog.ModalityType.MODELESS);
        var settings = model.realtimeSettings();
        JComboBox<Integer> frames = new JComboBox<>(new Integer[]{256,512,1024,2048});
        frames.setSelectedItem(settings.writeFrames());
        JSpinner buffer = new JSpinner(new SpinnerNumberModel(settings.hardwareBufferMs(),20.0,250.0,5.0));
        JSpinner target = new JSpinner(new SpinnerNumberModel(settings.targetFillBlocks(),1,settings.ringCapacityBlocks(),1));
        JComboBox<String> prefill = new JComboBox<>(new String[]{"50%", "75%"});
        prefill.setSelectedIndex(settings.prefillRatio() > .6 ? 1 : 0);
        JComboBox<JavaSoundRealtimeAdapter.Mode> mode = new JComboBox<>(JavaSoundRealtimeAdapter.Mode.values());
        mode.setSelectedItem(settings.mode());
        JComboBox<EditorProjectModel.ScopeMode> scope = new JComboBox<>(EditorProjectModel.ScopeMode.values());
        scope.setSelectedItem(model.scopeMode());
        JCheckBox timing = new JCheckBox("性能计时与分配抽样", model.performanceEnabled());
        JPanel options = new JPanel(new GridLayout(0,2,8,5));
        options.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        options.add(new JLabel("输出模式：BUFFERED 双线程 / DIRECT 对照")); options.add(mode);
        options.add(new JLabel("写入块 frames（Core 内部固定 256）")); options.add(frames);
        options.add(new JLabel("设备缓冲目标 ms（实际值由设备决定）")); options.add(buffer);
        options.add(new JLabel("PCM Ring 目标块数 / 容量 " + settings.ringCapacityBlocks())); options.add(target);
        options.add(new JLabel("设备实际容量预填充比例")); options.add(prefill);
        options.add(new JLabel("波形 OFF / MASTER / TRACKS（仅矩阵可见时采逐轨）")); options.add(scope);
        options.add(timing);
        JButton apply = new JButton("应用（输出参数变化会主动重启播放）"); options.add(apply);
        JButton effects = new JButton("编辑总线混响 / Phaser / EQ / 效果链");
        effects.addActionListener(e -> BusEffectEditorDialog.show(dialog,model)); options.add(effects);
        JTextArea report = new JTextArea(22,100);
        report.setEditable(false); report.setFont(RetroTrackerStyle.FONT_MONO_SM);
        report.setText(model.performanceReport());
        JButton copy = new JButton("一键复制报告");
        copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(report.getText()), null));
        options.add(copy);
        apply.addActionListener(e -> {
            try {
                model.setMonitoring((EditorProjectModel.ScopeMode) scope.getSelectedItem(), timing.isSelected());
                model.setRealtimeSettings(new JavaSoundRealtimeAdapter.Settings((Integer) frames.getSelectedItem(),
                        ((Number) buffer.getValue()).doubleValue(),settings.ringCapacityBlocks(),
                        ((Number) target.getValue()).intValue(),prefill.getSelectedIndex() == 0 ? .5 : .75,
                        (JavaSoundRealtimeAdapter.Mode) mode.getSelectedItem(), timing.isSelected()));
                report.setText(model.performanceReport());
            } catch (RuntimeException ex) { JOptionPane.showMessageDialog(dialog,ex.getMessage(),"音频设置",JOptionPane.ERROR_MESSAGE); }
        });
        Timer refresh = new Timer(1000,e -> {
            int pos = report.getCaretPosition();
            report.setText(model.performanceReport());
            report.setCaretPosition(Math.min(pos,report.getDocument().getLength()));
        });
        dialog.add(options,BorderLayout.NORTH); dialog.add(new JScrollPane(report),BorderLayout.CENTER);
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { refresh.stop(); }
        });
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.pack(); dialog.setLocationRelativeTo(parent); dialog.setVisible(true); refresh.start();
    }
}
