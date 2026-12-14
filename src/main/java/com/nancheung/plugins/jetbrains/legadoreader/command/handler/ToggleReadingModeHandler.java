package com.nancheung.plugins.jetbrains.legadoreader.command.handler;

import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiException;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.CommandPayload;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.SelectBookPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.EventPublisher;
import com.nancheung.plugins.jetbrains.legadoreader.event.SettingsChangedEvent;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 切换阅读模式指令处理器
 * 切换行内阅读模式的显示/隐藏状态，并通知订阅者重建分页结果
 * <p>
 * 行内阅读没有书架入口：开启时若还没有阅读会话，直接打开书架第一本书，
 * 用户无需先打开工具栏再双击书籍
 *
 * @author NanCheung
 */
@Slf4j
public class ToggleReadingModeHandler implements CommandHandler<CommandPayload> {

    /**
     * 服务端未记录阅读进度时从第一章开始
     */
    private static final int DEFAULT_CHAPTER_INDEX = 0;

    @Override
    public CommandType supportedType() {
        return CommandType.TOGGLE_READING_MODE;
    }

    @Override
    public void handle(Command command) {
        PluginSettingsStorage settingsStorage = PluginSettingsStorage.getInstance();

        boolean newState = settingsStorage.toggleReadingMode();

        log.info("切换阅读模式: {}", newState ? "已开启行内阅读模式" : "已关闭行内阅读模式");

        // 通知订阅者：行内模式开关变化需要按当前会话内容建立或清理分页结果
        EventPublisher.getInstance().publish(SettingsChangedEvent.displaySettings(newState));

        if (newState) {
            openFirstBookshelfBookAsync(command.project());
        }
    }

    /**
     * 尚无阅读会话时异步打开书架第一本书
     * <p>
     * 已在阅读时切换开关只是显示/隐藏当前章节，不能因此换书；
     * 取书架失败只记录日志，开关本身已经生效
     */
    private void openFirstBookshelfBookAsync(@Nullable Project project) {
        if (project == null || project.isDisposed() || hasReadingSession()) {
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                BookDTO book = firstBookshelfBook(ApiUtil.getBookshelf());
                if (book == null) {
                    log.warn("书架没有可打开的书籍，跳过自动打开");
                    return;
                }

                // 取书架期间用户可能已经自己选了书，此时不再抢焦点
                if (hasReadingSession()) {
                    log.debug("取书架期间已开始阅读，跳过自动打开");
                    return;
                }

                int chapterIndex = book.getDurChapterIndex() != null
                        ? book.getDurChapterIndex()
                        : DEFAULT_CHAPTER_INDEX;

                log.info("开启行内阅读且无阅读会话，自动打开书架第一本书: {}（章节 {}）",
                        book.getName(), chapterIndex);

                CommandBus.getInstance().dispatch(Command.of(
                        project,
                        CommandType.SELECT_BOOK,
                        new SelectBookPayload(book, chapterIndex)
                ));
            } catch (ApiException e) {
                log.warn("自动打开书架第一本书失败: {}", e.getUserMessage(), e);
            } catch (Exception e) {
                // 异步任务没有调用方等待，异常必须在这里处理，否则会被静默丢弃
                log.warn("自动打开书架第一本书失败", e);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 是否已有阅读会话（已有正在阅读的书籍）
     */
    private static boolean hasReadingSession() {
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        return session != null && session.book() != null;
    }

    /**
     * 书架第一本可阅读的书籍
     * <p>
     * 服务端返回顺序即书架顺序；没有书址的记录无法请求章节，直接跳过
     *
     * @param books 书架列表，可能为 null
     * @return 第一本可阅读的书籍，没有时返回 null
     */
    @Nullable
    private static BookDTO firstBookshelfBook(@Nullable List<BookDTO> books) {
        if (books == null) {
            return null;
        }
        return books.stream()
                .filter(book -> book != null
                        && book.getBookUrl() != null
                        && !book.getBookUrl().isBlank())
                .findFirst()
                .orElse(null);
    }
}
