package com.nancheung.plugins.jetbrains.legadoreader.service;

import lombok.experimental.UtilityClass;

import java.awt.FontMetrics;
import java.util.ArrayList;
import java.util.List;

/**
 * 文本排版分页引擎（纯函数，无状态）
 * <p>
 * 输入文本与字体度量，输出每页在原文中的字符区间。
 * 按逻辑行切分 → 依 {@link FontMetrics} 实际字宽折行 → 累计行高封页；
 * 折行时可优先落在空白或标点之后，且不会拆开 Unicode 代理对（emoji）。
 *
 * @author NanCheung
 */
@UtilityClass
public class TextLayoutEngine {

    /**
     * 可在其后断行的字符：空格与中英标点
     */
    private static final String BREAK_AFTER = " \t\u3000，。！？；：、）》」』】…—,.!?;:)]}\"’";

    /**
     * 页区间（左闭右开），偏移量相对传入的完整文本
     */
    public record PageRange(int pageIndex, int startOffset, int endOffset) {
    }

    /**
     * 计算分页
     *
     * @param text       完整文本
     * @param metrics    字体度量，用于测量字宽
     * @param maxWidth   可视宽度（像素）
     * @param maxHeight  可视高度（像素）
     * @param lineHeight 单行占用的行高（像素）
     * @return 页区间列表；文本为空时返回空列表
     */
    public List<PageRange> layout(String text, FontMetrics metrics, int maxWidth, int maxHeight, int lineHeight) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }

        // 尺寸不可用时退化为单页，避免把内容切成不可读的碎片
        if (metrics == null || maxWidth <= 0 || maxHeight <= 0 || lineHeight <= 0) {
            return List.of(new PageRange(0, 0, text.length()));
        }

        List<VisualLine> lines = wrap(text, metrics, maxWidth);
        return packIntoPages(lines, maxHeight, lineHeight);
    }

    /**
     * 按固定字数分页（行内阅读用）
     * <p>
     * 行内内容追加在代码行末尾，始终只有一个可见行，按像素尺寸排版会把整章压成极少数几页，
     * 因此改为固定字数切分。按码点计数，不会拆开 emoji 等代理对。
     *
     * @param text         完整文本
     * @param charsPerPage 每页字数，非正数时退化为单页
     * @return 页区间列表；文本为空时返回空列表
     */
    public List<PageRange> layoutByCharCount(String text, int charsPerPage) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }

        if (charsPerPage <= 0) {
            return List.of(new PageRange(0, 0, text.length()));
        }

        List<PageRange> pages = new ArrayList<>();
        int length = text.length();
        int start = 0;
        int pageIndex = 0;

        while (start < length) {
            int end = advanceByCodePoints(text, start, charsPerPage);
            pages.add(new PageRange(pageIndex++, start, end));
            start = end;
        }

        return List.copyOf(pages);
    }

    /**
     * 从 start 起前进指定码点数，返回偏移（不超过文本末尾）
     */
    private int advanceByCodePoints(String text, int start, int codePoints) {
        int length = text.length();
        int offset = start;
        int remaining = codePoints;

        while (remaining > 0 && offset < length) {
            offset += Character.charCount(text.codePointAt(offset));
            remaining--;
        }

        return Math.min(offset, length);
    }

    /**
     * 逻辑行内的视觉行（折行结果），start/end 为原文偏移
     */
    private record VisualLine(int start, int end) {
    }

    private List<VisualLine> wrap(String text, FontMetrics metrics, int maxWidth) {
        List<VisualLine> lines = new ArrayList<>();
        int length = text.length();
        int index = 0;

        while (index < length) {
            int lineEnd = index;
            while (lineEnd < length && text.charAt(lineEnd) != '\n') {
                lineEnd++;
            }

            if (lineEnd == index) {
                // 空行占一行高度
                lines.add(new VisualLine(index, index));
            } else {
                int cursor = index;
                while (cursor < lineEnd) {
                    int fitEnd = fitWithinWidth(text, cursor, lineEnd, metrics, maxWidth);
                    lines.add(new VisualLine(cursor, fitEnd));
                    cursor = fitEnd;
                }
            }

            index = lineEnd < length ? lineEnd + 1 : length;
        }

        return lines;
    }

    /**
     * 在 [start, end) 内找出能放进 maxWidth 的最远偏移
     * 优先落在断行机会处，找不到则按宽度硬切
     */
    private int fitWithinWidth(String text, int start, int end, FontMetrics metrics, int maxWidth) {
        int width = 0;
        int cursor = start;
        int lastBreak = -1;

        while (cursor < end) {
            int codePoint = text.codePointAt(cursor);
            int charCount = Character.charCount(codePoint);
            if (cursor + charCount > end) {
                break;
            }

            int charWidth = metrics.charWidth(codePoint);
            if (cursor > start && width + charWidth > maxWidth) {
                return lastBreak > start ? lastBreak : cursor;
            }

            width += charWidth;
            cursor += charCount;

            if (isBreakAfter(text, cursor - charCount)) {
                lastBreak = cursor;
            }
        }

        // 至少推进一个完整码点，避免零宽字符导致死循环
        return cursor > start ? cursor : Math.min(end, start + Character.charCount(text.codePointAt(start)));
    }

    private boolean isBreakAfter(String text, int index) {
        if (index < 0 || index >= text.length()) {
            return false;
        }
        char ch = text.charAt(index);
        return Character.isWhitespace(ch) || BREAK_AFTER.indexOf(ch) >= 0;
    }

    private List<PageRange> packIntoPages(List<VisualLine> lines, int maxHeight, int lineHeight) {
        List<PageRange> pages = new ArrayList<>();
        if (lines.isEmpty()) {
            return pages;
        }

        int pageIndex = 0;
        int pageStart = lines.get(0).start();
        int pageEnd = lines.get(0).end();
        int usedLines = 1;

        for (int i = 1; i < lines.size(); i++) {
            VisualLine line = lines.get(i);

            if ((long) (usedLines + 1) * lineHeight > maxHeight) {
                pages.add(new PageRange(pageIndex++, pageStart, pageEnd));
                pageStart = line.start();
                usedLines = 0;
            }

            pageEnd = Math.max(pageEnd, line.end());
            usedLines++;
        }

        pages.add(new PageRange(pageIndex, pageStart, pageEnd));
        return List.copyOf(pages);
    }
}
