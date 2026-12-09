package com.nancheung.plugins.jetbrains.legadoreader.service;

import org.junit.Test;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.font.FontRenderContext;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 排版分页引擎单元测试
 * 使用固定字宽的 FontMetrics 替身，避免依赖运行环境的真实字体度量
 *
 * @author NanCheung
 */
public class TextLayoutEngineTest {

    private static final Font FONT = new Font("Dialog", Font.PLAIN, 12);

    /**
     * 每字符 10px 宽、行高 20px 的度量
     */
    private static final int CHAR_WIDTH = 10;
    private static final int LINE_HEIGHT = 20;

    @Test
    public void emptyContentProducesNoPage() {
        assertTrue(TextLayoutEngine.layout("", metrics(), 100, 100, LINE_HEIGHT).isEmpty());
    }

    @Test
    public void shortContentFitsInSinglePage() {
        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layout("abc", metrics(), 100, 100, LINE_HEIGHT);

        assertEquals(1, pages.size());
        assertEquals(0, pages.getFirst().startOffset());
        assertEquals(3, pages.getFirst().endOffset());
    }

    @Test
    public void contentIsSplitWhenHeightExceeded() {
        // 每行 10 个字符、每页 2 行，25 个字符应分为 2 页
        String text = "a".repeat(25);

        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layout(text, metrics(), 100, 40, LINE_HEIGHT);

        assertEquals(2, pages.size());
        assertEquals(0, pages.getFirst().startOffset());
        assertEquals(20, pages.getFirst().endOffset());
        assertEquals(20, pages.get(1).startOffset());
        assertEquals(25, pages.get(1).endOffset());
    }

    @Test
    public void pageRangesAdvanceInOrderAndCoverWholeText() {
        String text = "a".repeat(120) + "\n" + "b".repeat(37);

        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layout(text, metrics(), 100, 60, LINE_HEIGHT);

        int cursor = 0;
        for (TextLayoutEngine.PageRange page : pages) {
            assertTrue("页区间必须向前推进", page.startOffset() >= cursor);
            assertTrue("页区间不能为空", page.endOffset() > page.startOffset());
            cursor = page.endOffset();
        }

        assertEquals("最后一页必须覆盖到文本末尾", text.length(), pages.getLast().endOffset());
    }

    @Test
    public void surrogatePairsAreNeverSplit() {
        String text = "😀".repeat(5);

        // 每行仅容纳一个码点，每页一行，强制在码点边界处翻页
        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layout(text, metrics(), CHAR_WIDTH, LINE_HEIGHT, LINE_HEIGHT);

        assertEquals(5, pages.size());
        for (TextLayoutEngine.PageRange page : pages) {
            assertEquals("页起点不应落在代理对中间", 0, page.startOffset() % 2);
            assertEquals("页终点不应落在代理对中间", 0, page.endOffset() % 2);
            assertEquals("每页应包含一个完整 emoji", 2, page.endOffset() - page.startOffset());
        }
    }

    @Test
    public void extremelyNarrowWidthStillAdvances() {
        String text = "abcdef";

        // 可视宽度小于单个字符宽度，仍须逐字符推进，不能丢内容也不能死循环
        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layout(text, metrics(), 1, 1000, LINE_HEIGHT);

        assertTrue(pages.size() >= 1);
        assertEquals(text.length(), pages.getLast().endOffset());

        int cursor = 0;
        for (TextLayoutEngine.PageRange page : pages) {
            assertTrue(page.endOffset() > page.startOffset());
            cursor = page.endOffset();
        }
        assertEquals(text.length(), cursor);
    }

    @Test
    public void lineBreakPrefersWhitespace() {
        String text = "hello world";

        // 每行 8 字符宽度：应在空格之后断行，而不是把单词切成 "hello wo" + "rld"
        List<TextLayoutEngine.PageRange> oneLinePerPage = TextLayoutEngine.layout(text, metrics(), 80, LINE_HEIGHT, LINE_HEIGHT);

        assertEquals(2, oneLinePerPage.size());
        assertEquals("hello ", text.substring(oneLinePerPage.getFirst().startOffset(), oneLinePerPage.getFirst().endOffset()));
        assertEquals("world", text.substring(oneLinePerPage.get(1).startOffset(), oneLinePerPage.get(1).endOffset()));

        // 两行高度足够时合并为一页
        List<TextLayoutEngine.PageRange> singlePage = TextLayoutEngine.layout(text, metrics(), 80, 40, LINE_HEIGHT);

        assertEquals(1, singlePage.size());
        assertEquals(text.length(), singlePage.getFirst().endOffset());
    }

    @Test
    public void blankLinesOccupyHeight() {
        // 两行内容之间夹 3 个空行，空行同样占行高，应被计入分页
        String text = "a\n\n\n\nb";

        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layout(text, metrics(), 100, 100, LINE_HEIGHT);

        assertEquals(1, pages.size());
        assertEquals(text.length(), pages.getFirst().endOffset());
    }

    @Test
    public void invalidSizeFallsBackToSinglePage() {
        String text = "abc";

        assertEquals(1, TextLayoutEngine.layout(text, metrics(), 0, 100, LINE_HEIGHT).size());
        assertEquals(1, TextLayoutEngine.layout(text, metrics(), 100, 0, LINE_HEIGHT).size());
        assertEquals(1, TextLayoutEngine.layout(text, metrics(), 100, 100, 0).size());
    }

    // ==================== 按字数分页（行内阅读） ====================

    @Test
    public void charCountLayoutSplitsByFixedLength() {
        String text = "a".repeat(70);

        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layoutByCharCount(text, 30);

        assertEquals(3, pages.size());
        assertEquals(0, pages.get(0).startOffset());
        assertEquals(30, pages.get(0).endOffset());
        assertEquals(30, pages.get(1).startOffset());
        assertEquals(60, pages.get(1).endOffset());
        assertEquals(60, pages.get(2).startOffset());
        assertEquals(70, pages.get(2).endOffset());
    }

    @Test
    public void charCountLayoutCountsByCodePoint() {
        // emoji 占 2 个 char 但只算 1 个字，30 个字应为 60 个 char
        String text = "😀".repeat(40);

        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layoutByCharCount(text, 30);

        assertEquals(2, pages.size());
        assertEquals(60, pages.get(0).endOffset());
        assertEquals(text.length(), pages.get(1).endOffset());

        for (TextLayoutEngine.PageRange page : pages) {
            assertEquals("页边界不应落在代理对中间", 0, page.startOffset() % 2);
            assertEquals("页边界不应落在代理对中间", 0, page.endOffset() % 2);
        }
    }

    @Test
    public void charCountLayoutKeepsNewlinesInOffsets() {
        // 换行符同样计入字数，保证页偏移与原文一一对应（进度同步依赖该偏移）
        String text = "ab\ncd\nef";

        List<TextLayoutEngine.PageRange> pages = TextLayoutEngine.layoutByCharCount(text, 3);

        assertEquals(3, pages.size());
        assertEquals("ab\n", text.substring(pages.get(0).startOffset(), pages.get(0).endOffset()));
        assertEquals("cd\n", text.substring(pages.get(1).startOffset(), pages.get(1).endOffset()));
        assertEquals("ef", text.substring(pages.get(2).startOffset(), pages.get(2).endOffset()));
    }

    @Test
    public void charCountLayoutHandlesEdgeInputs() {
        assertTrue(TextLayoutEngine.layoutByCharCount("", 30).isEmpty());
        assertTrue(TextLayoutEngine.layoutByCharCount(null, 30).isEmpty());

        // 非正数退化为单页，避免把内容切成不可读的碎片
        List<TextLayoutEngine.PageRange> single = TextLayoutEngine.layoutByCharCount("abcdef", 0);
        assertEquals(1, single.size());
        assertEquals(6, single.get(0).endOffset());
    }

    private static FontMetrics metrics() {
        return new FixedWidthMetrics(CHAR_WIDTH, LINE_HEIGHT);
    }

    /**
     * 固定字宽度量替身
     * 每个码点宽度相同，便于用确定性数据校验折行与分页边界
     */
    private static final class FixedWidthMetrics extends FontMetrics {

        private final int charWidth;
        private final int lineHeight;

        private FixedWidthMetrics(int charWidth, int lineHeight) {
            super(FONT);
            this.charWidth = charWidth;
            this.lineHeight = lineHeight;
        }

        @Override
        public Font getFont() {
            return FONT;
        }

        @Override
        public FontRenderContext getFontRenderContext() {
            return new FontRenderContext(null, false, false);
        }

        @Override
        public int getLeading() {
            return 0;
        }

        @Override
        public int getAscent() {
            return lineHeight;
        }

        @Override
        public int getDescent() {
            return 0;
        }

        @Override
        public int getHeight() {
            return lineHeight;
        }

        @Override
        public int getMaxAscent() {
            return lineHeight;
        }

        @Override
        public int getMaxDescent() {
            return 0;
        }

        @Override
        public int getMaxAdvance() {
            return charWidth;
        }

        @Override
        public int charWidth(char ch) {
            return charWidth;
        }

        @Override
        public int charWidth(int codePoint) {
            return charWidth;
        }

        @Override
        public int stringWidth(String str) {
            return str.length() * charWidth;
        }

        @Override
        public int charsWidth(char[] data, int off, int len) {
            return len * charWidth;
        }
    }
}
