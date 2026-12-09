package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.nancheung.plugins.jetbrains.legadoreader.common.ImageMarkup;
import org.jetbrains.annotations.Nullable;

import java.awt.FontMetrics;

/**
 * 分页管理器接口
 * 抽象分页行为，支持不同阅读模式
 *
 * @author NanCheung
 */
public interface IPaginationManager {

    /**
     * 分页上下文：由视图侧提供真实排版尺寸
     * <p>
     * 按像素尺寸排版的视图（ToolWindow）用前四个参数；
     * 只有一个可见行的行内阅读用 {@code charsPerPage} 按字数切分，此时其余参数不参与计算
     *
     * @param metrics      字体度量
     * @param maxWidth     可视宽度（像素）
     * @param maxHeight    可视高度（像素）
     * @param lineHeight   单行行高（像素）
     * @param charsPerPage 每页字数，非正数表示按像素尺寸排版
     */
    record PaginationContext(FontMetrics metrics, int maxWidth, int maxHeight, int lineHeight, int charsPerPage) {

        /**
         * 按像素尺寸排版（ToolWindow 正文面板）
         */
        public PaginationContext(FontMetrics metrics, int maxWidth, int maxHeight, int lineHeight) {
            this(metrics, maxWidth, maxHeight, lineHeight, 0);
        }

        /**
         * 按固定字数排版（编辑器行内阅读）
         */
        public static PaginationContext byCharCount(int charsPerPage) {
            return new PaginationContext(null, 0, 0, 0, charsPerPage);
        }

        /**
         * 是否按字数分页
         */
        public boolean isCharCountBased() {
            return charsPerPage > 0;
        }
    }

    /**
     * 重新分页
     *
     * @param content 章节内容
     * @param context 排版上下文
     */
    void paginate(String content, PaginationContext context);

    /**
     * 使用上次的内容与上下文重新分页，并尽量保持当前字符位置
     *
     * @return 重排后的当前页，无内容时返回 null
     */
    @Nullable
    PageData repaginate();

    /**
     * 获取当前页
     */
    @Nullable
    PageData getCurrentPage();

    /**
     * 下一页
     *
     * @return 新的当前页，已是最后一页返回 null
     */
    @Nullable
    PageData nextPage();

    /**
     * 上一页
     *
     * @return 新的当前页，已是第一页返回 null
     */
    @Nullable
    PageData previousPage();

    /**
     * 跳转到指定页
     */
    @Nullable
    PageData goToPage(int pageIndex);

    /**
     * 定位到包含指定字符偏移的页
     *
     * @param offset 章节内容内的字符偏移
     */
    @Nullable
    PageData goToOffset(int offset);

    /**
     * 获取总页数
     */
    int getTotalPages();

    /**
     * 当前页在章节内容中的起始偏移
     */
    int getCurrentStartOffset();

    /**
     * 当前分页对应的原文内容
     */
    @Nullable
    String getSourceContent();

    /**
     * 清空分页数据
     */
    void clear();

    /**
     * 是否是第一页
     */
    default boolean isFirstPage() {
        PageData current = getCurrentPage();
        return current != null && current.pageIndex() == 0;
    }

    /**
     * 是否是最后一页
     */
    default boolean isLastPage() {
        PageData current = getCurrentPage();
        return current != null && current.pageIndex() >= getTotalPages() - 1;
    }

    /**
     * 页数据（不可变）
     *
     * @param pageIndex   页码索引（从 0 开始）
     * @param startOffset 在章节内容中的起始偏移
     * @param endOffset   在章节内容中的结束偏移（不含）
     * @param content     当前页文本
     */
    record PageData(
            int pageIndex,
            int startOffset,
            int endOffset,
            String content
    ) {
        /**
         * 格式化为显示文本
         * 格式："   页码/总页数  内容..."
         * 行内阅读只有一个可见行，正文中的换行需压成空格，否则显示会断开；
         * 段评数量也只在行内隐藏（正文面板按设置决定是否保留），两者都只改显示、不动偏移
         */
        public String formatForDisplay(int totalPages) {
            return "   %d/%d %s".formatted(pageIndex + 1, totalPages, toSingleLine(content));
        }

        private static String toSingleLine(String text) {
            if (text == null) {
                return "";
            }
            return ImageMarkup.stripSegmentComments(text.replace('\n', ' ').replace('\r', ' '));
        }
    }
}
