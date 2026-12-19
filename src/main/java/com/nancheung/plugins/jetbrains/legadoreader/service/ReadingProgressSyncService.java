package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.common.ChapterOffsetMapper;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 阅读进度同步服务（Application Service）
 * <p>
 * 统一切章、跳转与翻页的进度回写：切章与跳转立即同步，翻页按防抖延迟同步，
 * 避免连续翻页产生大量请求。上报前把插件正文偏移换算回服务端原始正文偏移，
 * 否则阅读 APP 按原文定位时会出现位置偏差。
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class ReadingProgressSyncService {

    /**
     * 翻页防抖延迟：停止翻页一段时间后再上报最终位置
     */
    private static final long DEBOUNCE_DELAY_MS = 1000L;

    private final Object pendingLock = new Object();

    /**
     * 尚未执行的防抖同步任务
     */
    private ScheduledFuture<?> pendingSync;

    /**
     * 防抖任务的目标书籍与章节，会话切换后据此丢弃过期任务
     */
    private PendingTarget pendingTarget;

    /**
     * 防抖任务对应的阅读目标
     */
    private record PendingTarget(String bookUrl, int chapterIndex) {
    }

    public static ReadingProgressSyncService getInstance() {
        return ApplicationManager.getApplication().getService(ReadingProgressSyncService.class);
    }

    /**
     * 立即同步当前会话的阅读位置（切换章节后调用）
     */
    public void syncNow() {
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null) {
            return;
        }
        syncNow(session, session.caretOffset());
    }

    /**
     * 立即把指定偏移同步到服务端
     * <p>
     * 用于跳转场景：此时会话的 caretOffset 可能尚未被 UI 更新，需显式指定目标偏移
     *
     * @param preparedOffset 整理后正文中的字符偏移
     */
    public void syncNow(int preparedOffset) {
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null) {
            return;
        }
        syncNow(session, preparedOffset);
    }

    /**
     * 翻页后调用：防抖同步，停止翻页后再上报最终位置
     */
    public void scheduleSync() {
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null || session.book() == null) {
            return;
        }

        synchronized (pendingLock) {
            cancelPendingLocked();
            pendingTarget = new PendingTarget(session.book().getBookUrl(), session.currentChapterIndex());
            pendingSync = AppExecutorUtil.getAppScheduledExecutorService().schedule(
                    this::syncScheduledPosition,
                    DEBOUNCE_DELAY_MS,
                    TimeUnit.MILLISECONDS);
        }
    }

    /**
     * 取消尚未执行的防抖任务（返回书架、切换书籍时避免旧位置被回写）
     */
    public void cancelPending() {
        synchronized (pendingLock) {
            cancelPendingLocked();
        }
    }

    private void syncNow(ReadingSession session, int preparedOffset) {
        cancelPending();
        submit(session, preparedOffset);
    }

    private void syncScheduledPosition() {
        PendingTarget target;
        synchronized (pendingLock) {
            target = pendingTarget;
            pendingTarget = null;
            pendingSync = null;
        }

        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null || session.book() == null || target == null) {
            return;
        }

        // 防抖期间已切书或切章时，旧任务的位置不再对应当前会话，直接丢弃
        String currentBookUrl = session.book().getBookUrl();
        if (!Objects.equals(currentBookUrl, target.bookUrl())
                || session.currentChapterIndex() != target.chapterIndex()) {
            log.debug("阅读会话已切换，丢弃过期的进度同步");
            return;
        }

        submit(session, session.caretOffset());
    }

    private void cancelPendingLocked() {
        pendingTarget = null;
        if (pendingSync != null) {
            pendingSync.cancel(false);
            pendingSync = null;
        }
    }

    /**
     * 异步上报一次阅读进度，失败只记日志不影响阅读
     */
    private void submit(ReadingSession session, int preparedOffset) {
        BookDTO book = session.book();
        if (book == null || book.getName() == null || book.getAuthor() == null) {
            return;
        }

        int chapterIndex = session.currentChapterIndex();
        BookChapterDTO chapter = session.getCurrentChapter();
        String chapterTitle = chapter != null && chapter.getTitle() != null
                ? chapter.getTitle()
                : book.getDurChapterTitle();
        String preparedContent = session.currentContent();
        int safeOffset = Math.max(0, preparedOffset);

        CompletableFuture.runAsync(() -> {
            try {
                String rawContent = ChapterCacheService.getInstance().get(book.getBookUrl(), chapterIndex);
                String locatorContent = ContentPreparer.prepareLocatorText(rawContent);
                int locatorOffset = ChapterOffsetMapper.toLocatorOffset(locatorContent, preparedContent, safeOffset);
                int adjustedOffset = applyProgressSyncOffset(locatorContent, locatorOffset);
                ApiUtil.saveBookProgress(book, chapterIndex, chapterTitle, adjustedOffset);
                log.debug("同步阅读进度成功：{} - {}，整理后偏移 {}，定位偏移 {}，校准后 {}",
                        book.getName(), chapterTitle, safeOffset, locatorOffset, adjustedOffset);
            } catch (Exception e) {
                log.warn("同步阅读进度失败", e);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 应用「进度定位校准」：把位置按设置前后微调后再上报
     * <p>
     * 正值让 APP 打开时原阅读段落更靠上，负值更靠下，结果不超出定位文本范围
     */
    private static int applyProgressSyncOffset(@Nullable String locatorContent, int locatorOffset) {
        int calibration = PluginSettingsStorage.progressSyncOffset(PluginSettingsStorage.getInstance().getState());
        if (calibration == 0) {
            return locatorOffset;
        }

        int maxLength = locatorContent == null ? Integer.MAX_VALUE : locatorContent.length();
        long adjusted = (long) locatorOffset + calibration;
        return (int) Math.max(0, Math.min(adjusted, maxLength));
    }
}
