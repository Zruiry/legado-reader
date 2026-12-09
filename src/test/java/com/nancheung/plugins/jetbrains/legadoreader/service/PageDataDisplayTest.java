package com.nancheung.plugins.jetbrains.legadoreader.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * 页数据显示文本单元测试
 * 行内阅读只有一个可见行，换行与段评数量都只在显示层处理，不改变页偏移
 *
 * @author NanCheung
 */
public class PageDataDisplayTest {

    private static IPaginationManager.PageData page(String content) {
        return new IPaginationManager.PageData(0, 0, content.length(), content);
    }

    @Test
    public void collapsesNewlinesIntoSingleLine() {
        String display = page("第一行\n第二行").formatForDisplay(3);

        assertEquals("   1/3 第一行 第二行", display);
    }

    @Test
    public void hidesSegmentComments() {
        String display = page("正文。[99+]").formatForDisplay(2);

        assertEquals("   1/2 正文。", display);
    }

    @Test
    public void hasNoLineBreaksInAnyCase() {
        String display = page("甲\r\n乙[1024]丙").formatForDisplay(1);

        assertEquals("   1/1 甲  乙丙", display);
    }
}
