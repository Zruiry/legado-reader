package com.nancheung.plugins.jetbrains.legadoreader.presentation.common;

import com.intellij.ui.components.labels.LinkLabel;
import lombok.experimental.UtilityClass;

/**
 * 链接标签工具
 * <p>
 * 平台的 {@code LinkLabel.create(String, Runnable)} 已弃用，这里统一用监听器方式创建，
 * 避免各处重复写样板代码
 *
 * @author NanCheung
 */
@UtilityClass
public class LinkLabels {

    /**
     * 创建可点击文本链接
     *
     * @param text   显示文本
     * @param action 点击动作
     */
    public static LinkLabel<?> create(String text, Runnable action) {
        LinkLabel<Object> link = new LinkLabel<>(text, null);
        link.setListener((source, data) -> action.run(), null);
        return link;
    }
}
