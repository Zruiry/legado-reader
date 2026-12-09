package com.nancheung.plugins.jetbrains.legadoreader.model;

import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;

import java.util.List;

/**
 * 阅读会话（不可变）
 * <p>
 * caretOffset 是跨窗口共享的阅读位置：页码依赖窗口宽度无法共享，
 * 字符偏移与宽度无关，窗口据此在自己的分页结果中定位
 *
 * @param book                当前书籍
 * @param chapters            章节列表
 * @param currentChapterIndex 当前章节索引
 * @param currentContent      当前章节内容
 * @param caretOffset         章节正文内的字符偏移
 * @author NanCheung
 */
public record ReadingSession(
        BookDTO book,
        List<BookChapterDTO> chapters,
        int currentChapterIndex,
        String currentContent,
        int caretOffset
) {
    /**
     * 切换到下一章
     */
    public ReadingSession nextChapter() {
        return new ReadingSession(book, chapters, currentChapterIndex + 1, null, 0);
    }

    /**
     * 切换到上一章
     */
    public ReadingSession previousChapter() {
        return new ReadingSession(book, chapters, currentChapterIndex - 1, null, 0);
    }

    /**
     * 更新章节索引（内容与位置一并重置，等待重新加载）
     */
    public ReadingSession withChapterIndex(int newIndex) {
        return new ReadingSession(book, chapters, newIndex, null, 0);
    }

    /**
     * 更新章节内容
     */
    public ReadingSession withContent(String content) {
        return new ReadingSession(book, chapters, currentChapterIndex, content, caretOffset);
    }

    /**
     * 更新阅读位置
     */
    public ReadingSession withCaretOffset(int offset) {
        return new ReadingSession(book, chapters, currentChapterIndex, currentContent, offset);
    }

    /**
     * 获取当前章节
     *
     * @return 当前章节，如果索引无效则返回 null
     */
    public BookChapterDTO getCurrentChapter() {
        if (chapters == null || currentChapterIndex < 0 || currentChapterIndex >= chapters.size()) {
            return null;
        }
        return chapters.get(currentChapterIndex);
    }
}
