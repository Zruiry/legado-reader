package com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.components;

import javax.swing.KeyStroke;
import java.awt.event.KeyEvent;

/**
 * 快捷键录入的关键判定逻辑
 * <p>
 * 独立成纯函数以便单测：早期实现用 {@code KeyEvent.VK_*} 按位与判断修饰键，
 * 但这些常量并非位标志（VK_SHIFT=16、VK_CONTROL=17），会把字母键误判为修饰键。
 *
 * @author NanCheung
 */
public final class ShortcutCapture {

    private ShortcutCapture() {
    }

    /**
     * 单独按下修饰键时不作为完整快捷键，继续等待主键
     */
    public static boolean isModifierKey(int keyCode) {
        return switch (keyCode) {
            case KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL, KeyEvent.VK_ALT,
                 KeyEvent.VK_META, KeyEvent.VK_ALT_GRAPH -> true;
            default -> false;
        };
    }

    /**
     * 由键盘事件解析快捷键
     *
     * @return 快捷键；事件无法构成快捷键（仅修饰键或未定义键码）时返回 null
     */
    public static KeyStroke resolveKeyStroke(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.VK_UNDEFINED || isModifierKey(keyCode)) {
            return null;
        }
        return KeyStroke.getKeyStrokeForEvent(event);
    }

    /**
     * 是否为「确认」按键（无修饰的 Enter）
     */
    public static boolean isConfirmKey(KeyEvent event) {
        return event.getKeyCode() == KeyEvent.VK_ENTER && event.getModifiersEx() == 0;
    }

    /**
     * 是否为「取消」按键
     */
    public static boolean isCancelKey(KeyEvent event) {
        return event.getKeyCode() == KeyEvent.VK_ESCAPE;
    }
}
