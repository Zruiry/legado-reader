package com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.components;

import org.junit.Test;

import javax.swing.KeyStroke;
import java.awt.Component;
import java.awt.event.KeyEvent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 快捷键录入判定单元测试
 * <p>
 * 重点覆盖修饰键判断：早期实现用 {@code VK_*} 按位与判断，会把字母键误判为修饰键，
 * 导致「无法设置单字母快捷键」。
 *
 * @author NanCheung
 */
public class ShortcutCaptureTest {

    private static final Component DUMMY_SOURCE = new Component() {
    };

    private static KeyEvent keyEvent(int keyCode, int modifiersEx) {
        return new KeyEvent(DUMMY_SOURCE, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                modifiersEx, keyCode, KeyEvent.CHAR_UNDEFINED);
    }

    @Test
    public void modifierKeysAreDetected() {
        for (int keyCode : new int[]{KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL, KeyEvent.VK_ALT,
                KeyEvent.VK_META, KeyEvent.VK_ALT_GRAPH}) {
            assertTrue("应识别为修饰键: " + keyCode, ShortcutCapture.isModifierKey(keyCode));
        }
    }

    @Test
    public void letterAndDigitKeysAreNotModifiers() {
        // VK_SHIFT=16、VK_CONTROL=17、VK_ALT=18 并非位标志，逐个校验常见主键不被误判
        int[] mainKeys = {KeyEvent.VK_A, KeyEvent.VK_D, KeyEvent.VK_P, KeyEvent.VK_Z,
                KeyEvent.VK_0, KeyEvent.VK_1, KeyEvent.VK_F1, KeyEvent.VK_PAGE_UP,
                KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_SPACE};

        for (int keyCode : mainKeys) {
            assertFalse("不应被当成修饰键: " + keyCode, ShortcutCapture.isModifierKey(keyCode));
        }
    }

    @Test
    public void modifierOnlyKeyPressProducesNoShortcut() {
        assertNull(ShortcutCapture.resolveKeyStroke(keyEvent(KeyEvent.VK_CONTROL, KeyEvent.CTRL_DOWN_MASK)));
        assertNull(ShortcutCapture.resolveKeyStroke(keyEvent(KeyEvent.VK_SHIFT, KeyEvent.SHIFT_DOWN_MASK)));
        assertNull(ShortcutCapture.resolveKeyStroke(keyEvent(KeyEvent.VK_UNDEFINED, 0)));
    }

    @Test
    public void plainLetterKeyProducesShortcut() {
        KeyStroke keyStroke = ShortcutCapture.resolveKeyStroke(keyEvent(KeyEvent.VK_A, 0));

        assertNotNull("单字母按键应能构成快捷键", keyStroke);
        assertEquals(KeyEvent.VK_A, keyStroke.getKeyCode());
    }

    @Test
    public void combinationKeyProducesShortcut() {
        KeyStroke keyStroke = ShortcutCapture.resolveKeyStroke(
                keyEvent(KeyEvent.VK_P, KeyEvent.SHIFT_DOWN_MASK | KeyEvent.CTRL_DOWN_MASK));

        assertNotNull(keyStroke);
        assertEquals(KeyEvent.VK_P, keyStroke.getKeyCode());
        assertTrue("应保留修饰符", keyStroke.getModifiers() != 0);
    }

    @Test
    public void confirmAndCancelKeysAreRecognized() {
        assertTrue(ShortcutCapture.isConfirmKey(keyEvent(KeyEvent.VK_ENTER, 0)));
        assertFalse("带修饰的 Enter 应作为快捷键", ShortcutCapture.isConfirmKey(
                keyEvent(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK)));

        assertTrue(ShortcutCapture.isCancelKey(keyEvent(KeyEvent.VK_ESCAPE, 0)));
        assertFalse(ShortcutCapture.isCancelKey(keyEvent(KeyEvent.VK_A, 0)));
    }
}
