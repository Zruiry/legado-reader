package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.styling;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.UIUtil;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;

import javax.swing.*;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;

/**
 * 正文样式管理器
 * 负责封装 JTextPane 的样式应用逻辑
 * <p>
 * 段落类属性（行高、段间距、首行缩进、对齐）必须通过 StyledDocument 的段落属性设置,
 * 背景色为 null 时回退主题默认值，避免出现与主题不搭的纯黑/纯白
 *
 * @author NanCheung
 */
public class TextBodyStyling {

    /**
     * 应用样式到 JTextPane
     *
     * @param textPane   目标文本组件
     * @param fontColor  字体颜色
     * @param font       字体
     * @param lineHeight 行高倍数
     */
    public void apply(JTextPane textPane, JBColor fontColor, Font font, double lineHeight) {
        PluginSettingsStorage.State state = PluginSettingsStorage.getInstance().getState();

        textPane.setForeground(fontColor);
        textPane.setFont(font);
        textPane.setBackground(resolveBackground(state));

        applyParagraphAttributes(textPane, lineHeight, state);
    }

    /**
     * 从设置中读取并应用全部样式
     *
     * @param textPane 目标文本组件
     */
    public void applyFromSettings(JTextPane textPane) {
        PluginSettingsStorage.State state = PluginSettingsStorage.getInstance().getState();
        apply(textPane, state.textBodyFontColor, state.textBodyFont, state.textBodyLineHeight);
    }

    private void applyParagraphAttributes(JTextPane textPane, double lineHeight, PluginSettingsStorage.State state) {
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        StyleConstants.setLineSpacing(attributes, (float) (lineHeight - 1.0));
        StyleConstants.setSpaceBelow(attributes, positive(state.textBodyParagraphSpacing));
        StyleConstants.setFirstLineIndent(attributes, positive(state.textBodyFirstLineIndent));
        StyleConstants.setAlignment(attributes, toSwingAlignment(state.textBodyAlignment));

        StyledDocument document = textPane.getStyledDocument();
        document.setParagraphAttributes(0, document.getLength(), attributes, false);
    }

    private Color resolveBackground(PluginSettingsStorage.State state) {
        return state.textBodyBackgroundColor != null
                ? state.textBodyBackgroundColor
                : UIUtil.getPanelBackground();
    }

    private int toSwingAlignment(String name) {
        return switch (PluginSettingsStorage.TextAlignment.parse(name)) {
            case LEFT -> StyleConstants.ALIGN_LEFT;
            case CENTER -> StyleConstants.ALIGN_CENTER;
            case RIGHT -> StyleConstants.ALIGN_RIGHT;
            case JUSTIFIED -> StyleConstants.ALIGN_JUSTIFIED;
        };
    }

    private int positive(Integer value) {
        return value == null || value < 0 ? 0 : value;
    }
}
