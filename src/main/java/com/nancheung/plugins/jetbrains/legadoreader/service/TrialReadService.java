package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import lombok.extern.slf4j.Slf4j;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 试读书籍管理（Application Service）
 * <p>
 * 服务端的目录与正文接口要求书籍已入库，因此「打开查看」搜索书籍时必须先保存。
 * 为了不让试读污染用户书架，试读结束后把这本书从服务端移除；
 * 用户显式点击「加入书架」则撤销该标记，书籍保留。
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class TrialReadService {

    /**
     * 当前处于试读状态的书籍，未试读时为 null
     */
    private final AtomicReference<BookDTO> trialBook = new AtomicReference<>();

    public static TrialReadService getInstance() {
        return ApplicationManager.getApplication().getService(TrialReadService.class);
    }

    /**
     * 标记为试读书籍，并清理上一本未转正的试读书籍
     */
    public void markAsTrial(BookDTO book) {
        BookDTO previous = trialBook.getAndSet(book);

        // 换了另一本书试读时，上一本不再需要
        if (previous != null && !Objects.equals(previous.getBookUrl(), book.getBookUrl())) {
            deleteQuietly(previous);
        }
    }

    /**
     * 转为正式书籍：用户点击加入书架后不再清理
     */
    public void promote(String bookUrl) {
        BookDTO current = trialBook.get();
        if (current != null && Objects.equals(current.getBookUrl(), bookUrl)) {
            trialBook.compareAndSet(current, null);
            log.debug("试读书籍已加入书架，不再清理：{}", current.getName());
        }
    }

    /**
     * 结束试读：清掉为试读写入服务端的书籍
     */
    public void discardTrialBook() {
        BookDTO book = trialBook.getAndSet(null);
        if (book != null) {
            deleteQuietly(book);
        }
    }

    /**
     * 删除失败不影响阅读流程，只记录日志
     */
    private void deleteQuietly(BookDTO book) {
        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.deleteBook(book);
                log.info("已清理试读书籍：{}", book.getName());
            } catch (Exception e) {
                log.warn("清理试读书籍失败，书架可能残留该书：{}", book.getName(), e);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }
}
