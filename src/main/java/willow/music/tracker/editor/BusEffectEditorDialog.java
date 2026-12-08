package willow.music.tracker.editor;

import willow.music.tracker.core.dsp.EffectSpec;
import javax.swing.*;
import java.awt.*;
import java.util.*;

/** Editable ordered effect descriptors, retained by WTK/text codecs and Undo/Redo. */
final class BusEffectEditorDialog {
    private BusEffectEditorDialog() { }
    static void show(Component parent, EditorProjectModel model) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(parent),"总线效果链（随工程保存）",Dialog.ModalityType.MODELESS);
        JComboBox<String> buses = new JComboBox<>(model.buses().stream().map(b -> b.name()).toArray(String[]::new));
        DefaultListModel<EffectSpec> rows = new DefaultListModel<>();
        JList<EffectSpec> list = new JList<>(rows);
        list.setVisibleRowCount(9);
        JComboBox<EffectSpec.Kind> kind = new JComboBox<>(EffectSpec.Kind.values());
        JTextField parameters = new JTextField(54);
        JLabel help = new JLabel(" ");
        Runnable describe = () -> help.setText(switch ((EffectSpec.Kind) kind.getSelectedItem()) {
            case HPF,LPF -> "截止 Hz";
            case PEAK -> "中心 Hz / Q / 增益 dB";
            case CHORUS -> "速率 Hz / 延迟 ms / 深度 ms / 湿度 0..1 / 立体声相位 0..0.5";
            case BPM_DELAY -> "BPM / 左拍长 / 右拍长 / 反馈 / 阻尼 Hz / 湿度 / 乒乓 0或1";
            case REVERB -> "衰减秒数 / 阻尼 0.05..0.9 / 湿度 0..1";
            case PHASER -> "级数4/6/8 / 速率 Hz / 最低 Hz / 最高 Hz / 反馈 / 湿度 / 相位";
            case SATURATION -> "驱动 / 湿度 / 二倍过采样 0或1";
            case BALANCE -> "左右能量平衡 -0.95..0.95（正值偏右）";
            case ROOM -> "衰减 s / 阻尼 / 湿度 / 预延迟 ms / 早反射 / 房间尺度 / 立体声扩散";
        });
        kind.addActionListener(e -> describe.run()); describe.run();
        list.addListSelectionListener(e -> {
            EffectSpec selected = list.getSelectedValue(); if (selected == null) return;
            kind.setSelectedItem(selected.kind());
            parameters.setText(selected.toString().substring(selected.kind().name().length()).trim());
        });
        Runnable load = () -> {
            rows.clear();
            model.buses().get(buses.getSelectedIndex()).effectSpecs().forEach(rows::addElement);
            if (!rows.isEmpty()) list.setSelectedIndex(0);
        };
        buses.addActionListener(e -> load.run()); load.run();
        JPanel editor = new JPanel(new BorderLayout(6,5));
        editor.add(kind,BorderLayout.WEST); editor.add(parameters,BorderLayout.CENTER); editor.add(help,BorderLayout.SOUTH);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (String label : new String[]{"新增","更新","删除","上移","下移","应用到总线"}) {
            JButton button = new JButton(label); buttons.add(button);
            button.addActionListener(e -> {
                try {
                    int index = list.getSelectedIndex();
                    switch (label) {
                        case "新增" -> { rows.addElement(EffectSpec.parse(kind.getSelectedItem()+" "+parameters.getText())); list.setSelectedIndex(rows.size()-1); }
                        case "更新" -> { if (index>=0) rows.set(index,EffectSpec.parse(kind.getSelectedItem()+" "+parameters.getText())); }
                        case "删除" -> { if (index>=0) rows.remove(index); }
                        case "上移","下移" -> {
                            int next=index+(label.equals("上移")?-1:1);
                            if (index>=0 && next>=0 && next<rows.size()) { EffectSpec item=rows.remove(index); rows.add(next,item); list.setSelectedIndex(next); }
                        }
                        case "应用到总线" -> {
                            model.setBusEffects(buses.getSelectedIndex(),Collections.list(rows.elements()));
                        }
                    }
                } catch (RuntimeException ex) { JOptionPane.showMessageDialog(dialog,ex.getMessage(),"参数无效",JOptionPane.ERROR_MESSAGE); }
            });
        }
        JPanel south = new JPanel(new BorderLayout(0,8)); south.add(editor,BorderLayout.CENTER); south.add(buttons,BorderLayout.SOUTH);
        JPanel content = new JPanel(new BorderLayout(8,8)); content.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        content.add(buses,BorderLayout.NORTH);content.add(new JScrollPane(list),BorderLayout.CENTER);content.add(south,BorderLayout.SOUTH);
        dialog.setContentPane(content);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.pack();dialog.setLocationRelativeTo(parent);dialog.setVisible(true);
    }
}
