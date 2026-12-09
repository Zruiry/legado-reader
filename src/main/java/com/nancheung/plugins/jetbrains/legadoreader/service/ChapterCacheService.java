package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.util.concurrency.AppExecutorUtil;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 章节内容缓存服务（Application Service）
 * 按 LRU 策略缓存章节正文，供切章、预加载与断网重读使用
 * <p>
 * 缓存键为「书籍地址 + 章节索引」，不跨书复用；容量固定为 {@link #MAX_CACHE_SIZE} 章
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class ChapterCacheService {

    /**
     * 缓存容量（章节数）
     */
    private static final int MAX_CACHE_SIZE = 20;

    /**
     * 章节内容加载器，由调用方提供实际取数逻辑
     */
    @FunctionalInterface
    public interface ChapterLoader {
        String load(String bookUrl, int chapterIndex);
    }

    /**
     * 访问顺序的 LRU 缓存，超过容量自动淘汰最久未使用项
     */
    private final Map<String, String> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_CACHE_SIZE;
        }
    };

    public static ChapterCacheService getInstance() {
        return ApplicationManager.getApplication().getService(ChapterCacheService.class);
    }

    /**
     * 读取缓存
     *
     * @return 缓存内容，未命中返回 null
     */
    @Nullable
    public String get(@Nullable String bookUrl, int chapterIndex) {
        if (bookUrl == null) {
            return null;
        }
        synchronized (cache) {
            return cache.get(key(bookUrl, chapterIndex));
        }
    }

    /**
     * 写入缓存
     */
    public void put(@Nullable String bookUrl, int chapterIndex, @Nullable String content) {
        if (bookUrl == null || content == null) {
            return;
        }
        synchronized (cache) {
            cache.put(key(bookUrl, chapterIndex), content);
        }
    }

    /**
     * 优先读缓存，未命中时调用加载器回源并写入缓存
     * 回源失败时抛出加载器自身的异常，由调用方决定降级方式
     */
    @Nullable
    public String getOrLoad(@Nullable String bookUrl, int chapterIndex, @NotNull ChapterLoader loader) {
        String cached = get(bookUrl, chapterIndex);
        if (cached != null) {
            log.debug("章节缓存命中: book={}, index={}", bookUrl, chapterIndex);
            return cached;
        }

        String content = loader.load(bookUrl, chapterIndex);
        put(bookUrl, chapterIndex, content);
        return content;
    }

    /**
     * 异步预取指定章节（失败静默，不影响当前阅读）
     *
     * @param totalChapters 章节总数，用于边界检查；<=0 表示不校验
     */
    public void prefetch(@Nullable String bookUrl, int chapterIndex, int totalChapters, @NotNull ChapterLoader loader) {
        if (bookUrl == null || chapterIndex < 0) {
            return;
        }
        if (totalChapters > 0 && chapterIndex >= totalChapters) {
            return;
        }
        if (get(bookUrl, chapterIndex) != null) {
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                put(bookUrl, chapterIndex, loader.load(bookUrl, chapterIndex));
                log.debug("预取章节完成: book={}, index={}", bookUrl, chapterIndex);
            } catch (Exception e) {
                log.debug("预取章节失败（忽略）: book={}, index={}", bookUrl, chapterIndex, e);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 清空缓存（切换书源地址时调用）
     */
    public void clear() {
        synchronized (cache) {
            cache.clear();
        }
    }

    private String key(String bookUrl, int chapterIndex) {
        return bookUrl + "#" + chapterIndex;
    }
}
