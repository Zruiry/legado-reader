package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.handler;

import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiException;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.SelectBookPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.PaginationEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReadingEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.SettingsChangedEvent;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.MainReaderPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.TextBodyPanel;
import com.nancheung.plugins.jetbrains.legadoreader.service.ChapterCacheService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ContentPreparer;
import com.nancheung.plugins.jetbrains.legadoreader.service.IPaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationCoordinator;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import com.nancheung.plugins.jetbrains.legadoreader.storage.ReadingStatsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

import java.awt.Font;
import java.util.List;

/**
 * 主面板事件处理器
 * 负责处理所有 UI 事件的业务逻辑
 * <p>
 * 分页与光标定位全部基于字符偏移（相对章节正文），不再依赖页码,
 * 因为页码随窗口宽度变化，无法跨窗口共享
 *
 * @author NanCheung
 */
@Slf4j
public class MainPanelEventHandler {

    // ==================== 面板引用 ====================
    private final Project project;
    private final MainReaderPanel mainPanel;
    private final TextBodyPanel textBodyPanel;

    /**
     * 最近一次加载请求，用于失败重试
     */
    private volatile SelectBookPayload lastRequest;

    // ==================== 构造函数 ====================
    public MainPanelEventHandler(
            Project project,
            MainReaderPanel mainPanel,
            TextBodyPanel textBodyPanel) {
        this.project = project;
        this.mainPanel = mainPanel;
        this.textBodyPanel = textBodyPanel;
    }

    // ==================== 事件处理方法 ====================

    /**
     * 处理阅读事件
     */
    public void handleReadingEvent(ReadingEvent event) {
        switch (event.type()) {
            case CHAPTER_LOADING -> handleLoadingStarted(event);
            case CHAPTER_LOADED -> handleLoadingSuccess(event);
            case CHAPTER_LOAD_FAILED -> handleLoadingFailed(event);
            case SESSION_ENDED -> handleSessionEnded();
        }
    }

    /**
     * 处理分页事件
     * 开启多窗口同步时，其他窗口的翻页也会带动本窗口定位到同一字符偏移；
     * 关闭时只响应本窗口发起的翻页
     */
    public void handlePaginationEvent(PaginationEvent event) {
        if (event.type() != PaginationEvent.PaginationEventType.PAGE_CHANGED) {
            return;
        }

        boolean fromThisWindow = event.belongsTo(project);
        if (!fromThisWindow && !windowSyncEnabled()) {
            log.debug("多窗口同步未开启，跳过其他窗口的翻页事件");
            return;
        }

        if (!textBodyPanel.isContentVisible()) {
            log.debug("正文面板不可见，跳过光标同步");
            return;
        }

        // 页码依赖窗口宽度，跟随方必须按字符偏移在自己分页结果中重新定位
        int startOffset = event.startOffset();
        if (!fromThisWindow) {
            IPaginationManager.PageData page = toolWindowPagination().goToOffset(startOffset);
            if (page == null) {
                log.debug("本窗口尚无分页数据，跳过其他窗口的翻页同步");
                return;
            }
            startOffset = page.startOffset();
        }

        // 直接用字符偏移定位，避免经页码换算
        int textPosition = textBodyPanel.toTextPosition(startOffset);
        textBodyPanel.setCaretPosition(textPosition);
        textBodyPanel.scrollToPosition(textPosition);

        ReadingSessionManager.getInstance().setCaretOffset(startOffset);

        log.debug("光标同步完成：页码 {}/{}, 偏移 {}，来源窗口={}",
                event.currentPage(), event.totalPages(), startOffset,
                fromThisWindow ? "本窗口" : "其他窗口");
    }

    /**
     * 处理设置变更事件
     * 字体或行高变化会改变每页容量，需要重排并保持阅读位置
     */
    public void handleSettingsChangedEvent(SettingsChangedEvent event) {
        if (event.type() != SettingsChangedEvent.SettingsChangedType.FONT_SETTINGS
                && event.type() != SettingsChangedEvent.SettingsChangedType.ALL_SETTINGS) {
            return;
        }

        log.info("收到设置变更事件，刷新正文面板字体样式");

        if (!textBodyPanel.isContentVisible()) {
            log.debug("正文面板不可见，跳过字体刷新");
            return;
        }

        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null || session.currentContent() == null) {
            log.debug("无当前阅读会话，跳过字体刷新");
            return;
        }

        PluginSettingsStorage.State state = PluginSettingsStorage.getInstance().getState();
        JBColor fontColor = event.fontColor() != null ? event.fontColor() : state.textBodyFontColor;
        Font font = event.font() != null ? event.font() : state.textBodyFont;
        double lineHeight = event.lineHeight() != null ? event.lineHeight() : state.textBodyLineHeight;

        textBodyPanel.applyStyle(fontColor, font, lineHeight);

        // 插图开关变化后需要按新设置重新整理正文，图片与段评数量才会立即出现或消失
        boolean showImages = PluginSettingsStorage.showBodyImage(state);
        boolean contentChanged = textBodyPanel.isRenderedWithBodyImages() != showImages;
        String content = session.currentContent();

        if (contentChanged) {
            String refreshed = reprepareContent(session);
            if (refreshed != null) {
                content = refreshed;
            }
            textBodyPanel.setChapterText(chapterTitle(session), content);
            log.info("插图显示开关变更，已重新整理正文：showImages={}", showImages);
        }

        // 内容或排版尺寸变化后重排，并按原字符偏移复位
        PaginationCoordinator coordinator = PaginationCoordinator.getInstance(project);
        IPaginationManager.PageData page = contentChanged
                ? coordinator.paginateContent(content, session.caretOffset())
                : coordinator.repaginate();
        if (page != null) {
            int textPosition = textBodyPanel.toTextPosition(page.startOffset());
            textBodyPanel.setCaretPosition(textPosition);
            textBodyPanel.scrollToPosition(textPosition);
        }

        log.debug("字体样式已更新：color={}, font={}, lineHeight={}",
                fontColor, font.getFamily() + "/" + font.getSize(), lineHeight);
    }

    /**
     * 按当前设置重新整理当前章节内容，并写回会话供两个阅读视图共用
     * <p>
     * 原文仍在章节缓存里（缓存保存的是服务端原文），因此无需重新请求
     *
     * @return 整理后的正文；原文已不在缓存时返回 null
     */
    @Nullable
    private String reprepareContent(ReadingSession session) {
        BookDTO book = session.book();
        int chapterIndex = session.currentChapterIndex();
        if (book == null) {
            return null;
        }

        String raw = ChapterCacheService.getInstance().get(book.getBookUrl(), chapterIndex);
        if (raw == null) {
            log.warn("章节原文不在缓存中，本次设置变更不生效，切换章节后恢复：{}", chapterIndex);
            return null;
        }

        String prepared = ContentPreparer.prepare(raw);
        ReadingSessionManager.getInstance().setContent(prepared);
        return prepared;
    }

    /**
     * 当前章节标题
     * 会话中的章节列表可能尚未就绪，取不到时返回空串（正文仍可正常显示）
     */
    private static String chapterTitle(ReadingSession session) {
        List<BookChapterDTO> chapters = session.chapters();
        int index = session.currentChapterIndex();
        if (chapters == null || index < 0 || index >= chapters.size()) {
            return "";
        }
        String title = chapters.get(index).getTitle();
        return title == null ? "" : title;
    }

    // ==================== 私有处理方法 ====================

    /**
     * 处理"开始加载"事件
     */
    private void handleLoadingStarted(ReadingEvent event) {
        if (event.book() != null && event.chapter() != null && event.chapter().getIndex() != null) {
            lastRequest = new SelectBookPayload(event.book(), event.chapter().getIndex());
        }

        log.info("UI 进入加载状态: book={}, chapterIndex={}",
                event.book() != null ? event.book().getName() : "?",
                event.chapter() != null ? event.chapter().getIndex() : -1);

        // 切换到正文面板并显示加载态
        mainPanel.showTextBodyPanel();
        textBodyPanel.showLoading();

        // 获取焦点
        textBodyPanel.requestTextFocus();
    }

    /**
     * 处理"加载成功"事件
     */
    private void handleLoadingSuccess(ReadingEvent event) {
        log.info("UI 加载成功: book={}, chapter={}", event.book().getName(), event.chapter().getTitle());

        textBodyPanel.setChapterText(event.chapter().getTitle(), event.content());
        textBodyPanel.applyStyleFromSettings();

        // 章节列表就绪，刷新目录与书签并高亮当前章
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session != null && session.chapters() != null) {
            mainPanel.getChapterListPanel().setChapters(session.chapters(), session.currentChapterIndex());
        }
        mainPanel.getBookmarkListPanel().refresh();

        // 按面板真实尺寸分页，并定位到事件携带的共享偏移
        int caretOffset = Math.max(0, event.chapterPosition());
        ReadingSessionManager.getInstance().setCaretOffset(caretOffset);

        // 章节开始即计入阅读时长；重复事件只会重置计时起点，不会重复累计
        ReadingStatsStorage.getInstance().startSession(System.currentTimeMillis());

        IPaginationManager.PageData page = PaginationCoordinator.getInstance(project)
                .paginateContent(event.content(), caretOffset);

        if (page != null) {
            int textPosition = textBodyPanel.toTextPosition(page.startOffset());
            textBodyPanel.setCaretPosition(textPosition);
            textBodyPanel.scrollToPosition(textPosition);
        }

        // 内容与光标都就绪后再收起加载动画，否则正文区会一直显示「正在加载」
        textBodyPanel.showContent();
    }

    /**
     * 处理"加载失败"事件
     */
    private void handleLoadingFailed(ReadingEvent event) {
        log.warn("UI 加载失败: book={}, chapterIndex={}, error={}",
                event.book() != null ? event.book().getName() : "?",
                event.chapter() != null ? event.chapter().getIndex() : -1,
                event.error() != null ? event.error().getMessage() : "Unknown");

        textBodyPanel.showError(buildErrorMessage(event.error()), this::retryLastRequest);

        if (Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableErrorLog)) {
            // 使用 warn 级：error 级会被平台当作插件缺陷上报给 JetBrains
            log.warn("章节加载失败", event.error());
        }
    }

    /**
     * 处理"会话结束"事件
     */
    private void handleSessionEnded() {
        log.info("会话结束，返回书架");

        PaginationCoordinator.getInstance(project).reset();
        lastRequest = null;

        ReadingStatsStorage.getInstance().settle(System.currentTimeMillis());

        mainPanel.getChapterListPanel().clear();
        mainPanel.getBookmarkListPanel().refresh();
        mainPanel.showBookshelfPanel();

        // 会话可能在加载中被结束，同样要收起加载动画
        textBodyPanel.showContent();
        textBodyPanel.setText("");
    }

    /**
     * 重试最近一次加载请求
     */
    private void retryLastRequest() {
        SelectBookPayload request = lastRequest;
        if (request == null) {
            log.debug("没有可重试的加载请求");
            return;
        }

        log.info("重试加载章节: {}", request.chapterIndex());
        CommandBus.getInstance().dispatchAsync(Command.of(project, CommandType.SELECT_BOOK, request));
    }

    /**
     * 多窗口同步：把当前会话直接渲染到本窗口
     * <p>
     * 新建阅读面板时调用，避免其他窗口已在阅读而本窗口还停留在书架
     *
     * @return 是否已恢复；未开启同步或没有可恢复的会话时返回 false
     */
    public boolean restoreCurrentSession() {
        if (!windowSyncEnabled()) {
            return false;
        }

        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null || session.book() == null || session.currentContent() == null) {
            return false;
        }

        BookChapterDTO chapter = session.getCurrentChapter();
        if (chapter == null) {
            return false;
        }

        log.info("多窗口同步：恢复阅读进度到本窗口，book={}, chapterIndex={}, offset={}",
                session.book().getName(), session.currentChapterIndex(), session.caretOffset());

        mainPanel.showTextBodyPanel();
        handleLoadingSuccess(ReadingEvent.chapterLoaded(
                null,
                null,
                session.book(),
                chapter,
                session.currentContent(),
                session.caretOffset(),
                ReadingEvent.Direction.JUMP
        ));
        return true;
    }

    /**
     * 是否启用多窗口阅读进度同步
     */
    private static boolean windowSyncEnabled() {
        return PluginSettingsStorage.windowSyncEnabled(PluginSettingsStorage.getInstance().getState());
    }

    /**
     * 本窗口正文面板的分页结果
     */
    private IPaginationManager toolWindowPagination() {
        return PaginationManager.getInstance(project).forMode(PaginationManager.Mode.TOOL_WINDOW);
    }

    /**
     * 从异常链中提取可读的失败原因
     */
    private static String buildErrorMessage(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ApiException apiException) {
                String message = apiException.getUserMessage();

                // 服务端业务失败多由书源抓取异常引起，提示换源比展示底层报错更可操作
                if (apiException.getReason() == ApiException.Reason.SERVER_ERROR) {
                    return message + "\n若为在线搜书打开失败，请返回搜索结果换一个书源重试。";
                }
                return message;
            }
        }

        String message = error != null ? error.getMessage() : null;
        return message != null && !message.isBlank() ? message : "加载失败，请检查阅读服务后重试。";
    }
}
