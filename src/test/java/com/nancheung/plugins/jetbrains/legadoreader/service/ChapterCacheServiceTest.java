package com.nancheung.plugins.jetbrains.legadoreader.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * 章节缓存单元测试
 * 覆盖 LRU 淘汰与缓存命中路径
 *
 * @author NanCheung
 */
public class ChapterCacheServiceTest {

    private static final int MAX_CACHE_SIZE = 20;

    @Test
    public void returnsCachedContentWithoutLoadingAgain() {
        ChapterCacheService cache = new ChapterCacheService();
        cache.put("book-1", 3, "正文");

        int[] loadCount = {0};
        String content = cache.getOrLoad("book-1", 3, (url, index) -> {
            loadCount[0]++;
            return "回源内容";
        });

        assertEquals("正文", content);
        assertEquals("命中缓存时不应回源", 0, loadCount[0]);
    }

    @Test
    public void loadsAndStoresOnCacheMiss() {
        ChapterCacheService cache = new ChapterCacheService();

        String content = cache.getOrLoad("book-1", 0, (url, index) -> "第" + index + "章");

        assertEquals("第0章", content);
        assertEquals("回源结果应写入缓存", "第0章", cache.get("book-1", 0));
    }

    @Test
    public void cacheIsScopedByBookUrl() {
        ChapterCacheService cache = new ChapterCacheService();
        cache.put("book-1", 0, "A");

        assertNull("不同书籍不应共用缓存", cache.get("book-2", 0));
        assertEquals("A", cache.get("book-1", 0));
    }

    @Test
    public void evictsLeastRecentlyUsedEntryWhenOverCapacity() {
        ChapterCacheService cache = new ChapterCacheService();

        // 写满容量后再访问第 0 章，使其成为最近使用项
        for (int i = 0; i < MAX_CACHE_SIZE; i++) {
            cache.put("book", i, "content-" + i);
        }
        assertNotNull(cache.get("book", 0));

        // 触发一次淘汰，最久未使用的第 1 章应被移除
        cache.put("book", MAX_CACHE_SIZE, "content-" + MAX_CACHE_SIZE);

        assertNull("最早且未被再次访问的条目应被淘汰", cache.get("book", 1));
        assertNotNull("近期访问过的条目应保留", cache.get("book", 0));
        assertNotNull("新写入的条目应存在", cache.get("book", MAX_CACHE_SIZE));
    }

    @Test
    public void clearRemovesAllEntries() {
        ChapterCacheService cache = new ChapterCacheService();
        cache.put("book", 0, "A");
        cache.clear();

        assertNull(cache.get("book", 0));
    }

    @Test
    public void nullBookUrlIsIgnored() {
        ChapterCacheService cache = new ChapterCacheService();
        cache.put(null, 0, "A");

        assertNull(cache.get(null, 0));
    }
}
