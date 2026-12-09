package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.nancheung.plugins.jetbrains.legadoreader.common.ImageMarkup;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.Nullable;

/**
 * 正文整理入口
 * <p>
 * 服务端原文不能直接渲染：需要先按替换规则净化，再整理图片标记。
 * 两步的顺序有意义——替换规则面对的是源站的原始文本，整理则会改变文本长度，
 * 因此所有调用点都必须走这里，避免顺序不一致导致偏移错乱。
 * <p>
 * 整理结果既用于渲染也用于分页，「打开章节」与「设置变更后刷新」共用同一入口。
 *
 * @author NanCheung
 */
@UtilityClass
public class ContentPreparer {

    /**
     * 把服务端原文整理为可直接渲染与分页的正文
     * <p>
     * 段评数量等内联装饰跟随「显示正文插图」开关
     *
     * @param rawContent 服务端原文
     * @return 整理后的正文；入参为空时原样返回
     */
    @Nullable
    public static String prepare(@Nullable String rawContent) {
        if (rawContent == null || rawContent.isEmpty()) {
            return rawContent;
        }

        String purified = ReplaceRuleService.getInstance().apply(rawContent);
        boolean keepSegmentComment = PluginSettingsStorage.showBodyImage(
                PluginSettingsStorage.getInstance().getState());
        return ImageMarkup.sanitizeForReading(purified, keepSegmentComment);
    }
}
