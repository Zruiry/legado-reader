package com.nancheung.plugins.jetbrains.legadoreader.command.handler;

import com.intellij.util.concurrency.AppExecutorUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.CommandPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.EventPublisher;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReadingEvent;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSessionState;
import com.nancheung.plugins.jetbrains.legadoreader.service.ChapterCacheService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReadingSessionStateMachine;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReplaceRuleService;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 下一章指令处理器
 *
 * @author NanCheung
 */
@Slf4j
public class NextChapterHandler implements CommandHandler<CommandPayload> {

    @Override
    public CommandType supportedType() {
        return CommandType.NEXT_CHAPTER;
    }

    @Override
    public void handle(Command command) {
        ReadingSessionManager sessionManager = ReadingSessionManager.getInstance();
        ReadingSessionStateMachine stateMachine = ReadingSessionStateMachine.getInstance();
        EventPublisher publisher = EventPublisher.getInstance();

        ReadingSession session = sessionManager.getSession();

        // 1. 前置检查：是否有当前阅读会话
        if (session == null) {
            log.warn("没有当前阅读会话");
            return;
        }

        // 2. 前置检查：是否已经是最后一章
        int currentIndex = sessionManager.getCurrentChapterIndex();
        List<BookChapterDTO> chapters = session.chapters();
        if (chapters == null || currentIndex >= chapters.size() - 1) {
            log.warn("已经是最后一章");
            return;
        }

        // 3. 检查当前状态，防止重复加载
        if (stateMachine.isLoading()) {
            log.warn("当前正在加载中，忽略切换章节请求");
            return;
        }

        // 4. 状态转换：READING → LOADING
        if (!stateMachine.transition(ReadingSessionState.LOADING)) {
            log.warn("当前状态不允许切换章节");
            return;
        }

        // 5. 准备数据
        int nextIndex = currentIndex + 1;
        BookDTO book = session.book();
        BookChapterDTO tempChapter = new BookChapterDTO();
        tempChapter.setIndex(nextIndex);

        log.info("开始切换到下一章: {} -> {}", currentIndex, nextIndex);

        // 6. 发布"章节加载开始"事件
        publisher.publish(ReadingEvent.chapterLoading(
                command.project(),
                command.id(),
                book,
                tempChapter,
                ReadingEvent.Direction.NEXT
        ));

        // 7. 异步加载数据
        CompletableFuture.runAsync(() -> {
            try {
                BookChapterDTO chapter = chapters.get(nextIndex);
                // 缓存保留原文，净化在渲染前进行，规则变更可即时生效
                String content = ReplaceRuleService.getInstance().apply(
                        ChapterCacheService.getInstance()
                                .getOrLoad(book.getBookUrl(), nextIndex, ApiUtil::getBookContent));

                // 7.1 更新会话
                sessionManager.nextChapter();
                sessionManager.setContent(content);

                // 7.2 状态转换：LOADING → READING
                stateMachine.transition(ReadingSessionState.READING);

                // 7.3 发布"章节加载成功"事件
                publisher.publish(ReadingEvent.chapterLoaded(
                        command.project(),
                        command.id(),
                        book,
                        chapter,
                        content,
                        0,
                        ReadingEvent.Direction.NEXT
                ));

                log.info("切换到下一章成功：{}", chapter.getTitle());

                // 7.4 预取后续章节并异步同步进度
                ChapterCacheService.getInstance()
                        .prefetch(book.getBookUrl(), nextIndex + 1, chapters.size(), ApiUtil::getBookContent);
                syncProgressAsync(book, nextIndex, chapter.getTitle(), 0);

            } catch (Exception e) {
                // 失败处理：回滚状态
                sessionManager.previousChapter();
                stateMachine.transition(ReadingSessionState.READING);

                publisher.publish(ReadingEvent.chapterLoadFailed(
                        command.project(),
                        command.id(),
                        book,
                        tempChapter,
                        e,
                        ReadingEvent.Direction.NEXT
                ));

                if (Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableErrorLog)) {
                    // 使用 warn 级：error 级会被平台当作插件缺陷上报给 JetBrains
                    log.warn("切换到下一章失败", e);
                }
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 异步同步阅读进度到服务器
     */
    private void syncProgressAsync(BookDTO book, int chapterIndex, String chapterTitle, int position) {
        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.saveBookProgress(book.getAuthor(), book.getName(), chapterIndex, chapterTitle, position);
                log.debug("同步阅读进度成功：{} - {}", book.getName(), chapterTitle);
            } catch (Exception e) {
                log.warn("同步阅读进度失败", e);
                // 忽略同步失败，不影响阅读体验
            }
        }, AppExecutorUtil.getAppExecutorService());
    }
}
