package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.nancheung.plugins.jetbrains.legadoreader.common.ImageMarkup;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.NotNull;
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

    /**
     * 生成与阅读 APP 净化正文等价的「进度定位文本」
     * <p>
     * 阅读 APP 保存的 durChapterPos 基于它净化后的正文：替换规则生效，
     * 每个图片标记（含内联 SVG 段评）在排版中只占 1 个字符。
     * 上报偏移与恢复阅读位置都以该文本为基准，避免原文里超长 SVG 把位置放大到章尾。
     *
     * @param rawContent 服务端原始正文
     * @return 定位文本；入参为空时返回空串
     */
    @NotNull
    public static String prepareLocatorText(@Nullable String rawContent) {
        if (rawContent == null || rawContent.isEmpty()) {
            return "";
        }
        String purified = ReplaceRuleService.getInstance().applyRegardlessOfSwitch(rawContent);
        return ImageMarkup.toLocatorText(purified);
    }
}
