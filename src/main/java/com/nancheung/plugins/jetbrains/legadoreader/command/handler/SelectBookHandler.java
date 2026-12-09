package com.nancheung.plugins.jetbrains.legadoreader.command.handler;

import com.intellij.util.concurrency.AppExecutorUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.SelectBookPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.EventPublisher;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReadingEvent;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSessionState;
import com.nancheung.plugins.jetbrains.legadoreader.service.ChapterCacheService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ContentPreparer;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReadingSessionStateMachine;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 选择书籍指令处理器
 * 处理从书架选择书籍、跳转到指定章节的操作
 *
 * @author NanCheung
 */
@Slf4j
public class SelectBookHandler implements CommandHandler<SelectBookPayload> {

    @Override
    public CommandType supportedType() {
        return CommandType.SELECT_BOOK;
    }

    @Override
    public void handle(Command command) {
        EventPublisher publisher = EventPublisher.getInstance();
        ReadingSessionStateMachine stateMachine = ReadingSessionStateMachine.getInstance();

        // 1. 获取参数
        if (!(command.payload() instanceof SelectBookPayload(BookDTO book, int chapterIndex))) {
            log.warn("参数类型错误");
            return;
        }

        log.info("加载章节: book={}, chapterIndex={}", book.getName(), chapterIndex);

        // 2. 检查当前状态，防止重复加载
        if (stateMachine.isLoading()) {
            log.warn("当前正在加载中，忽略新的加载请求");
            return;
        }

        // 3. 状态转换到加载中
        if (!stateMachine.transition(ReadingSessionState.LOADING)) {
            log.warn("当前状态不允许加载章节");
            return;
        }

        // 4. 创建临时章节对象，发布加载开始事件
        BookChapterDTO tempChapter = new BookChapterDTO();
        tempChapter.setIndex(chapterIndex);
        publisher.publish(ReadingEvent.chapterLoading(
                command.project(),
                command.id(),
                book,
                tempChapter,
                ReadingEvent.Direction.JUMP
        ));

        // 5. 异步获取章节列表和内容
        CompletableFuture.runAsync(() -> {
            try {
                // 获取章节列表
                List<BookChapterDTO> chapters = ApiUtil.getChapterList(book.getBookUrl());

                // 边界检查
                if (chapters == null || chapterIndex < 0 || chapterIndex >= chapters.size()) {
                    throw new IllegalArgumentException("章节索引越界: " + chapterIndex);
                }

                BookChapterDTO chapter = chapters.get(chapterIndex);

                // 缓存保留原文，净化与整理在渲染前进行，设置变更可即时生效
                // 整理必须早于分页：内联 SVG 装饰图标的 base64 会被分页当成正文
                String content = ContentPreparer.prepare(
                        ChapterCacheService.getInstance()
                                .getOrLoad(book.getBookUrl(), chapterIndex, ApiUtil::getBookContent));

                // 创建并设置会话
                ReadingSession session = new ReadingSession(book, chapters, chapterIndex, content, 0);
                ReadingSessionManager.getInstance().setSession(session);

                // 状态转换到阅读中
                stateMachine.transition(ReadingSessionState.READING);

                // 发布加载成功事件
                int position = resumePosition(book, chapterIndex, content);
                publisher.publish(ReadingEvent.chapterLoaded(
                        command.project(),
                        command.id(),
                        book,
                        chapter,
                        content,
                        position,
                        ReadingEvent.Direction.JUMP
                ));

                log.info("章节加载成功: {}", chapter.getTitle());

                // 预取下一章并异步同步进度
                ChapterCacheService.getInstance()
                        .prefetch(book.getBookUrl(), chapterIndex + 1, chapters.size(), ApiUtil::getBookContent);
                syncProgressAsync(book, chapterIndex, chapter.getTitle(), position);

            } catch (Exception e) {
                // 状态转换到错误
                stateMachine.transition(ReadingSessionState.ERROR);

                // 发布加载失败事件
                publisher.publish(ReadingEvent.chapterLoadFailed(
                        command.project(),
                        command.id(),
                        book,
                        tempChapter,
                        e,
                        ReadingEvent.Direction.JUMP
                ));

                if (Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableErrorLog)) {
                    // 使用 warn 级：error 级会被平台当作插件缺陷上报给 JetBrains
                    log.warn("章节加载失败", e);
                }
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 计算续读位置
     * <p>
     * 服务端保存的偏移基于它自己返回的原文，而插件正文经过替换规则与图片标记整理后长度会变，
     * 两者基准可能不同。偏移超出当前正文长度说明基准不一致，按章首处理，
     * 否则会被当作末页直接跳到章尾。
     *
     * @return 正文内的字符偏移
     */
    private static int resumePosition(BookDTO book, int chapterIndex, String content) {
        if (chapterIndex != book.getDurChapterIndex() || book.getDurChapterPos() == null) {
            return 0;
        }

        int saved = book.getDurChapterPos();
        int length = content == null ? 0 : content.length();
        if (saved <= 0 || saved > length) {
            if (saved > length) {
                log.info("服务端进度偏移超出当前正文长度，按章首处理: saved={}, length={}", saved, length);
            }
            return 0;
        }

        return saved;
    }

    private void syncProgressAsync(BookDTO book, int chapterIndex, String chapterTitle, int position) {
        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.saveBookProgress(book.getAuthor(), book.getName(), chapterIndex, chapterTitle, position);
                log.debug("同步阅读进度成功：{} - {}", book.getName(), chapterTitle);
            } catch (Exception e) {
                log.warn("同步阅读进度失败", e);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }
}
