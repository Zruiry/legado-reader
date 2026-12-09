package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.components.JBPanel;
import com.nancheung.plugins.jetbrains.legadoreader.event.PaginationEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReadingEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.SettingsChangedEvent;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.common.UIEventSubscriber;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.handler.MainPanelEventHandler;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.BookmarkListPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.BookshelfPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.ChapterListPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.SearchBookPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.TextBodyPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.styling.TextBodyStyling;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationCoordinator;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

/**
 * 阅读面板（每个 IDE 窗口一个实例）
 * 面板组件由 {@code ReaderPanelService} 按窗口持有，不再使用全局单例
 * <p>
 * 目录与书签以工具栏按钮弹出的悬浮框呈现，不占用正文空间
 *
 * @author NanCheung
 */
@Slf4j
@Getter
public class MainReaderPanel extends UIEventSubscriber {

    // ==================== 卡片常量 ====================
    private static final String CARD_BOOKSHELF = "BOOKSHELF";
    private static final String CARD_TEXT_BODY = "TEXT_BODY";
    private static final String CARD_SEARCH = "SEARCH";

    // ==================== 悬浮框常量 ====================
    private static final int LIST_POPUP_WIDTH = 320;
    private static final int LIST_POPUP_HEIGHT = 420;

    // ==================== 根面板 ====================
    private JBPanel<?> rootPanel;
    private CardLayout mainCardLayout;

    // ==================== 子面板组件 ====================
    private final Project project;
    private BookshelfPanel bookshelfPanel;
    private TextBodyPanel textBodyPanel;
    private ChapterListPanel chapterListPanel;
    private BookmarkListPanel bookmarkListPanel;
    private SearchBookPanel searchBookPanel;

    /**
     * 目录 / 书签列表悬浮框，同一时刻只保留一个
     */
    private JBPopup listPopup;

    // ==================== 事件处理器 ====================
    private final MainPanelEventHandler eventHandler;

    // ==================== 样式管理器 ====================
    private final TextBodyStyling textBodyStyling = new TextBodyStyling();

    // ==================== 构造函数 ====================
    public MainReaderPanel(@NotNull Project project) {
        super();
        this.project = project;

        log.info("创建阅读面板: panel@{} project={}",
                Integer.toHexString(System.identityHashCode(this)), project.getName());

        // 创建 UI 组件
        createRootPanel();

        // 创建事件处理器
        this.eventHandler = new MainPanelEventHandler(project, this, textBodyPanel);

        // 正文区尺寸变化会改变每页容量，需要按新尺寸重排并保持阅读位置
        textBodyPanel.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                PaginationCoordinator.getInstance(project).onPanelResized();
            }
        });

        // 初始加载
        initialLoad();
    }

    // ==================== 组件创建方法 ====================

    /**
     * 创建根面板
     */
    private void createRootPanel() {
        mainCardLayout = new CardLayout();
        rootPanel = new JBPanel<>(mainCardLayout);

        // 创建书架面板
        bookshelfPanel = new BookshelfPanel(project);
        rootPanel.add(bookshelfPanel, CARD_BOOKSHELF);

        // 创建正文面板与目录 / 书签面板（后两者仅作为悬浮框内容，不直接入布局）
        textBodyPanel = new TextBodyPanel(project, this);
        chapterListPanel = new ChapterListPanel(project);
        bookmarkListPanel = new BookmarkListPanel(project);
        rootPanel.add(textBodyPanel, CARD_TEXT_BODY);

        // 在线搜书
        searchBookPanel = new SearchBookPanel(project);
        rootPanel.add(searchBookPanel, CARD_SEARCH);

        // 默认显示书架
        mainCardLayout.show(rootPanel, CARD_BOOKSHELF);
    }

    // ==================== 列表悬浮框 ====================

    /**
     * 弹出章节目录列表，已弹出时收起
     */
    public void showChapterListPopup() {
        if (isListPopupVisible()) {
            hideListPopups();
            return;
        }

        listPopup = createListPopup("章节目录", chapterListPanel, chapterListPanel.getFocusComponent());
        showListPopup(listPopup);

        // 悬浮框显示后列表才有实际尺寸，此时才滚得动，否则会停留在列表开头
        ApplicationManager.getApplication().invokeLater(chapterListPanel::revealCurrentChapter);
    }

    /**
     * 弹出书签列表，已弹出时收起
     */
    public void showBookmarkListPopup() {
        if (isListPopupVisible()) {
            hideListPopups();
            return;
        }

        listPopup = createListPopup("书签", bookmarkListPanel, bookmarkListPanel.getFocusComponent());
        showListPopup(listPopup);
    }

    /**
     * 收起已弹出的列表悬浮框
     * 列表内容随时可变（章节切换、会话结束），过期时必须主动收起
     */
    public void hideListPopups() {
        if (listPopup == null) {
            return;
        }

        if (listPopup.isVisible()) {
            listPopup.cancel();
        }
        listPopup = null;
    }

    private boolean isListPopupVisible() {
        return listPopup != null && listPopup.isVisible();
    }

    /**
     * 创建列表悬浮框
     * 内容直接复用目录 / 书签面板，保留搜索过滤、双击跳转与 Delete 删除等既有交互
     *
     * @param title         悬浮框标题
     * @param content       内容组件
     * @param focusComponent 弹出后接收焦点的组件
     */
    private JBPopup createListPopup(String title, JComponent content, JComponent focusComponent) {
        JBPopup popup = JBPopupFactory.getInstance()
                .createComponentPopupBuilder(content, focusComponent)
                .setTitle(title)
                .setResizable(true)
                .setMovable(true)
                .setRequestFocus(true)
                .setCancelOnClickOutside(true)
                .createPopup();
        popup.setSize(new Dimension(LIST_POPUP_WIDTH, LIST_POPUP_HEIGHT));
        return popup;
    }

    /**
     * 显示悬浮框：优先挂在正文工具栏下方，工具栏不可见时退回窗口居中
     */
    private void showListPopup(JBPopup popup) {
        JComponent toolbar = textBodyPanel.getToolbarComponent();
        if (toolbar != null && toolbar.isShowing()) {
            popup.showUnderneathOf(toolbar);
        } else {
            popup.showCenteredInCurrentWindow(project);
        }
    }

    /**
     * 显示在线搜书面板
     */
    public void showSearchPanel() {
        mainCardLayout.show(rootPanel, CARD_SEARCH);
        searchBookPanel.focusKeyword();
    }

    // ==================== 初始化方法 ====================

    /**
     * 初始加载
     * 开启多窗口同步且已有阅读会话时直接恢复正文，否则显示书架
     */
    private void initialLoad() {
        if (eventHandler.restoreCurrentSession()) {
            return;
        }

        bookshelfPanel.refreshBookshelf();
    }

    // ==================== 面板切换方法 ====================

    /**
     * 显示书架面板
     */
    public void showBookshelfPanel() {
        mainCardLayout.show(rootPanel, CARD_BOOKSHELF);
    }

    /**
     * 显示正文面板
     */
    public void showTextBodyPanel() {
        mainCardLayout.show(rootPanel, CARD_TEXT_BODY);
    }

    // ==================== 公共接口方法 ====================

    /**
     * 获取根组件
     */
    public JComponent getComponent() {
        return rootPanel;
    }

    /**
     * 初始化地址历史记录
     * 在 ToolWindow 首次显示时调用
     */
    public void initAddressHistory() {
        bookshelfPanel.initAddressHistory();
    }

    // ==================== 事件处理方法 ====================

    @Override
    protected void onReadingEvent(ReadingEvent event) {
        // 章节切换或会话结束后列表内容已过期，先收起悬浮框
        if (event.type() == ReadingEvent.ReadingEventType.CHAPTER_LOADING
                || event.type() == ReadingEvent.ReadingEventType.SESSION_ENDED) {
            hideListPopups();
        }

        eventHandler.handleReadingEvent(event);
    }

    @Override
    protected void onPaginationEvent(PaginationEvent event) {
        eventHandler.handlePaginationEvent(event);
    }

    @Override
    protected void onSettingsChangedEvent(SettingsChangedEvent event) {
        eventHandler.handleSettingsChangedEvent(event);
    }
}
