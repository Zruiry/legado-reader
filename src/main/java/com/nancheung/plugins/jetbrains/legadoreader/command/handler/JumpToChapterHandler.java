package com.nancheung.plugins.jetbrains.legadoreader.command.handler;

import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.JumpToChapterPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.EventPublisher;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReadingEvent;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSessionState;
import com.nancheung.plugins.jetbrains.legadoreader.service.ChapterCacheService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReadingSessionStateMachine;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReplaceRuleService;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import com.intellij.util.concurrency.AppExecutorUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 跳转章节指令处理器
 * 用于目录面板双击跳转，复用当前会话的章节列表，不重新拉取目录
 *
 * @author NanCheung
 */
@Slf4j
public class JumpToChapterHandler implements CommandHandler<JumpToChapterPayload> {

    @Override
    public CommandType supportedType() {
        return CommandType.JUMP_TO_CHAPTER;
    }

    @Override
    public void handle(Command command) {
        if (!(command.payload() instanceof JumpToChapterPayload(int chapterIndex, int targetOffset))) {
            log.warn("参数类型错误");
            return;
        }

        ReadingSessionManager sessionManager = ReadingSessionManager.getInstance();
        ReadingSessionStateMachine stateMachine = ReadingSessionStateMachine.getInstance();
        EventPublisher publisher = EventPublisher.getInstance();

        ReadingSession session = sessionManager.getSession();
        if (session == null) {
            log.warn("没有当前阅读会话，忽略章节跳转");
            return;
        }

        List<BookChapterDTO> chapters = session.chapters();
        if (chapters == null || chapterIndex < 0 || chapterIndex >= chapters.size()) {
            log.warn("章节索引越界，忽略跳转: {}", chapterIndex);
            return;
        }

        int offset = Math.max(0, targetOffset);

        if (chapterIndex == sessionManager.getCurrentChapterIndex()) {
            // 同章节跳转（如书签定位）：复用当前内容重新按偏移定位，避免重复回源
            relocateCurrentChapter(command, session, offset);
            return;
        }

        if (stateMachine.isLoading()) {
            log.warn("当前正在加载中，忽略章节跳转");
            return;
        }

        if (!stateMachine.transition(ReadingSessionState.LOADING)) {
            log.warn("当前状态不允许跳转章节");
            return;
        }

        BookDTO book = session.book();
        BookChapterDTO chapter = chapters.get(chapterIndex);

        publisher.publish(ReadingEvent.chapterLoading(
                command.project(),
                command.id(),
                book,
                chapter,
                ReadingEvent.Direction.JUMP
        ));

        CompletableFuture.runAsync(() -> {
            try {
                // 缓存保留原文，净化在渲染前进行，规则变更可即时生效
                String content = ReplaceRuleService.getInstance().apply(
                        ChapterCacheService.getInstance()
                                .getOrLoad(book.getBookUrl(), chapterIndex, ApiUtil::getBookContent));

                sessionManager.setChapterIndex(chapterIndex);
                sessionManager.setContent(content);

                stateMachine.transition(ReadingSessionState.READING);

                publisher.publish(ReadingEvent.chapterLoaded(
                        command.project(),
                        command.id(),
                        book,
                        chapter,
                        content,
                        offset,
                        ReadingEvent.Direction.JUMP
                ));

                log.info("跳转到章节成功：{}，偏移 {}", chapter.getTitle(), offset);

                ChapterCacheService.getInstance().prefetch(book.getBookUrl(), chapterIndex + 1, chapters.size(), ApiUtil::getBookContent);

                syncProgressAsync(book, chapterIndex, chapter.getTitle(), offset);

            } catch (Exception e) {
                stateMachine.transition(ReadingSessionState.READING);

                publisher.publish(ReadingEvent.chapterLoadFailed(
                        command.project(),
                        command.id(),
                        book,
                        chapter,
                        e,
                        ReadingEvent.Direction.JUMP
                ));

                if (Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableErrorLog)) {
                    // 使用 warn 级：error 级会被平台当作插件缺陷上报给 JetBrains
                    log.warn("跳转章节失败", e);
                }
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 同章节内跳转：直接用当前内容重新派发加载成功事件，由 UI 侧按偏移定位
     */
    private void relocateCurrentChapter(Command command, ReadingSession session, int offset) {
        String content = session.currentContent();
        BookChapterDTO chapter = session.getCurrentChapter();

        if (content == null || content.isEmpty() || chapter == null) {
            log.debug("当前章节内容缺失，忽略同章节跳转");
            return;
        }

        ReadingSessionManager.getInstance().setCaretOffset(offset);

        EventPublisher.getInstance().publish(ReadingEvent.chapterLoaded(
                command.project(),
                command.id(),
                session.book(),
                chapter,
                content,
                offset,
                ReadingEvent.Direction.JUMP
        ));
    }

    private void syncProgressAsync(BookDTO book, int chapterIndex, String chapterTitle, int position) {
        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.saveBookProgress(book.getAuthor(), book.getName(), chapterIndex, chapterTitle, position);
            } catch (Exception e) {
                log.warn("同步阅读进度失败", e);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }
}
