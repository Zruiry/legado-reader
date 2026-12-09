package com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.components;

import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.MouseShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;

/**
 * 快捷键录入对话框
 * <p>
 * 键盘组合与鼠标按键（含滚轮）都可录入：鼠标快捷键同样属于 keymap 的一部分，
 * 只支持键盘会漏掉「中键双击」「Ctrl+滚轮」这类现有绑定。
 *
 * @author NanCheung
 */
public final class ShortcutCaptureDialog extends DialogWrapper {

    /**
     * 单独按下修饰键时不作为完整快捷键，继续等待主键
     */
    private static boolean isModifierKey(int keyCode) {
        return switch (keyCode) {
            case KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL, KeyEvent.VK_ALT,
                 KeyEvent.VK_META, KeyEvent.VK_ALT_GRAPH -> true;
            default -> false;
        };
    }

    private final JBLabel capturedLabel = new JBLabel();
    private final JComponent captureArea;

    private Shortcut captured;

    private ShortcutCaptureDialog(@Nullable Component parent, @NotNull String actionName) {
        super(parent, true);
        setTitle("设置快捷键：" + actionName);
        captureArea = createCaptureArea();
        init();
        getOKAction().setEnabled(false);
    }

    /**
     * 弹出录入对话框
     *
     * @return 录入的快捷键；取消或未录入时返回 null
     */
    @Nullable
    public static Shortcut capture(@Nullable Component parent, @NotNull String actionName) {
        ShortcutCaptureDialog dialog = new ShortcutCaptureDialog(parent, actionName);
        return dialog.showAndGet() ? dialog.captured : null;
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JBPanel<?> panel = new JBPanel<>(new BorderLayout(0, JBUI.scale(8)));
        panel.setPreferredSize(JBUI.size(360, 150));

        JBLabel hint = new JBLabel("请按下要设置的快捷键（键盘组合，或鼠标按键 / 滚轮）");
        panel.add(hint, BorderLayout.NORTH);
        panel.add(captureArea, BorderLayout.CENTER);

        return panel;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return captureArea;
    }

    private JComponent createCaptureArea() {
        capturedLabel.setHorizontalAlignment(SwingConstants.CENTER);
        capturedLabel.setText("等待输入…");
        capturedLabel.setForeground(JBColor.GRAY);

        JBPanel<?> area = new JBPanel<>(new BorderLayout());
        area.setBorder(JBUI.Borders.customLine(UIUtil.getBoundsColor(), 1));
        area.setFocusable(true);
        area.add(capturedLabel, BorderLayout.CENTER);

        area.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                onKeyPressed(e);
            }
        });

        area.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                onMousePressed(e);
            }
        });

        area.addMouseWheelListener(new MouseWheelListener() {
            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                onMouseWheelMoved(e);
            }
        });

        return area;
    }

    private void onKeyPressed(KeyEvent event) {
        if (ShortcutCapture.isCancelKey(event)) {
            doCancelAction();
            return;
        }
        if (ShortcutCapture.isConfirmKey(event)) {
            doOKAction();
            return;
        }

        // 用 KeyStroke 解析事件，避免自行换算新旧两套修饰符掩码
        KeyStroke keyStroke = ShortcutCapture.resolveKeyStroke(event);
        if (keyStroke == null) {
            // 仅按下修饰键，等待主键
            event.consume();
            return;
        }

        setCaptured(new KeyboardShortcut(keyStroke, null));
        event.consume();
    }

    private void onMousePressed(MouseEvent event) {
        // 与 platform 一致地使用扩展修饰符掩码（CTRL_DOWN_MASK 等）
        setCaptured(new MouseShortcut(event.getButton(), event.getModifiersEx(), event.getClickCount()));
        event.consume();
    }

    private void onMouseWheelMoved(MouseWheelEvent event) {
        int button = event.getWheelRotation() < 0
                ? MouseShortcut.BUTTON_WHEEL_UP
                : MouseShortcut.BUTTON_WHEEL_DOWN;
        setCaptured(new MouseShortcut(button, event.getModifiersEx(), 1));
        event.consume();
    }

    private void setCaptured(Shortcut shortcut) {
        captured = shortcut;
        capturedLabel.setForeground(null);
        capturedLabel.setText(KeymapUtil.getShortcutText(shortcut));
        getOKAction().setEnabled(true);
    }
}
