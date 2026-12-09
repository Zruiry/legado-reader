package com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.components;

import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.keymap.Keymap;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.TableView;
import com.intellij.util.ui.ColumnInfo;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.ListTableModel;
import com.nancheung.plugins.jetbrains.legadoreader.service.ShortcutService;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 快捷键设置面板
 * <p>
 * 改动先缓冲在面板内，点「确定 / 应用」才写入 keymap，与设置对话框的取消语义保持一致；
 * 「设置」为覆盖式替换（清掉该动作现有快捷键后再写入），避免快捷键越积越多。
 *
 * @author NanCheung
 */
@Slf4j
public final class ShortcutPanel extends JBPanel<ShortcutPanel> {

    /**
     * 待写入 keymap 的改动：动作 id → 目标快捷键
     */
    private final Map<String, Shortcut[]> pendingChanges = new LinkedHashMap<>();

    private final ListTableModel<String> tableModel;
    private final TableView<String> table;
    private final JBLabel hintLabel = new JBLabel();

    private final JButton assignButton = new JButton("设置");
    private final JButton clearButton = new JButton("清除");
    private final JButton restoreButton = new JButton("恢复默认");

    public ShortcutPanel() {
        super(new BorderLayout(0, JBUI.scale(5)));

        tableModel = new ListTableModel<>(new ColumnInfo[]{createFunctionColumn(), createShortcutColumn()},
                new ArrayList<>(ShortcutService.actionIds()));
        table = new TableView<>(tableModel);
        table.setPreferredScrollableViewportSize(JBUI.size(480, 200));
        table.setShowGrid(false);

        add(createHeader(), BorderLayout.NORTH);
        add(new JBScrollPane(table), BorderLayout.CENTER);
        add(createButtonRow(), BorderLayout.SOUTH);

        bindButtons();
        updateHint();
    }

    // ==================== 对外接口 ====================

    /**
     * 是否有未写入的改动
     */
    public boolean isModified() {
        return !pendingChanges.isEmpty();
    }

    /**
     * 把缓冲的改动写入 keymap
     */
    public void applyChanges() {
        if (pendingChanges.isEmpty()) {
            return;
        }

        pendingChanges.forEach((actionId, shortcuts) -> {
            ShortcutService.replace(actionId, shortcuts);
            log.info("快捷键已更新：{} = {}", ShortcutService.displayName(actionId),
                    ShortcutService.describe(shortcuts));
        });

        pendingChanges.clear();
        refreshTable();
    }

    /**
     * 丢弃未写入的改动（设置对话框取消 / 重置时调用）
     */
    public void reset() {
        if (pendingChanges.isEmpty()) {
            return;
        }
        pendingChanges.clear();
        refreshTable();
    }

    // ==================== 组件构建 ====================

    private JComponent createHeader() {
        JBPanel<?> header = new JBPanel<>(new BorderLayout(0, JBUI.scale(3)));
        header.setBorder(JBUI.Borders.emptyBottom(3));
        header.add(hintLabel, BorderLayout.NORTH);
        header.add(new JBLabel("<html>「设置」会替换该功能的现有快捷键；鼠标按键与滚轮同样可以录入。</html>"),
                BorderLayout.SOUTH);
        return header;
    }

    private JComponent createButtonRow() {
        JBPanel<?> row = new JBPanel<>(new FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0));
        row.add(assignButton);
        row.add(clearButton);
        row.add(restoreButton);
        return row;
    }

    private ColumnInfo<String, String> createFunctionColumn() {
        return new ColumnInfo<>("功能") {
            @Override
            public String valueOf(String actionId) {
                return ShortcutService.displayName(actionId);
            }
        };
    }

    private ColumnInfo<String, String> createShortcutColumn() {
        return new ColumnInfo<>("快捷键") {
            @Override
            public String valueOf(String actionId) {
                return ShortcutService.describe(effectiveShortcuts(actionId));
            }
        };
    }

    private void bindButtons() {
        assignButton.addActionListener(e -> assignShortcut());
        clearButton.addActionListener(e -> {
            String actionId = selectedActionId();
            if (actionId != null) {
                // 空数组即「无快捷键」，需显式写入才能覆盖继承来的默认值
                pendingChanges.put(actionId, Shortcut.EMPTY_ARRAY);
                refreshTable();
            }
        });
        restoreButton.addActionListener(e -> {
            String actionId = selectedActionId();
            if (actionId != null) {
                pendingChanges.put(actionId, ShortcutService.defaults(actionId));
                refreshTable();
            }
        });

        table.getSelectionModel().addListSelectionListener(e -> updateHint());
    }

    // ==================== 操作 ====================

    private void assignShortcut() {
        String actionId = selectedActionId();
        if (actionId == null) {
            return;
        }

        Shortcut captured = ShortcutCaptureDialog.capture(this, ShortcutService.displayName(actionId));
        if (captured == null) {
            return;
        }

        if (captured instanceof KeyboardShortcut keyboardShortcut
                && !confirmConflicts(actionId, keyboardShortcut)) {
            return;
        }

        pendingChanges.put(actionId, new Shortcut[]{captured});
        refreshTable();
    }

    /**
     * 与其他动作冲突时二次确认
     *
     * @return 是否继续
     */
    private boolean confirmConflicts(String actionId, KeyboardShortcut shortcut) {
        List<String> conflicts = ShortcutService.conflictNames(actionId, shortcut);
        if (conflicts.isEmpty()) {
            return true;
        }

        int choice = Messages.showYesNoDialog(this,
                "「%s」已被这些功能占用：%s%n继续设置会同时影响该功能，是否继续？"
                        .formatted(ShortcutService.describe(new Shortcut[]{shortcut}), String.join("、", conflicts)),
                "快捷键冲突",
                Messages.getWarningIcon());

        return choice == Messages.YES;
    }

    /**
     * 动作的目标快捷键：优先取缓冲的改动，否则取 keymap 当前值
     */
    private Shortcut[] effectiveShortcuts(String actionId) {
        Shortcut[] pending = pendingChanges.get(actionId);
        return pending != null ? pending : ShortcutService.current(actionId);
    }

    @Nullable
    private String selectedActionId() {
        return table.getSelectedObject();
    }

    private void refreshTable() {
        tableModel.fireTableDataChanged();
        updateHint();
    }

    private void updateHint() {
        Keymap keymap = ShortcutService.activeKeymap();
        boolean modifiable = keymap.canModify();

        assignButton.setEnabled(modifiable);
        clearButton.setEnabled(modifiable);
        restoreButton.setEnabled(modifiable);

        if (!modifiable) {
            hintLabel.setForeground(JBColor.RED);
            hintLabel.setText("当前快捷键方案「%s」不可修改，请先在 IDE 的 Keymap 设置中复制为自定义方案。"
                    .formatted(keymap.getPresentableName()));
            return;
        }

        String pendingInfo = pendingChanges.isEmpty() ? "" : "（有 %d 项改动待应用）".formatted(pendingChanges.size());
        hintLabel.setForeground(null);
        hintLabel.setText("当前方案：%s%s".formatted(keymap.getPresentableName(), pendingInfo));
    }
}
