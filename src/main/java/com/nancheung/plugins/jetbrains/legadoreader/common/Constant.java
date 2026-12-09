package com.nancheung.plugins.jetbrains.legadoreader.common;

public interface Constant {
    /**
     * 插件包名
     */
    String PLUGIN_PACKAGE = "com.nancheung.plugins.jetbrains.legado-reader";
    /**
     * 插件id前缀
     */
    String PLUGIN_ID_PREFIX = "com.nancheung.legado-reader";
    /**
     * 插件设置id
     */
    String PLUGIN_SETTING_ID = PLUGIN_ID_PREFIX + ".setting";
    
    /**
     * action id前缀
     */
    String PLUGIN_ACTION_ID_PREFIX = PLUGIN_ID_PREFIX + ".action";
    
    /**
     * action 上一章id
     */
    String PLUGIN_ACTION_PREVIOUS_CHAPTER_ID = PLUGIN_ACTION_ID_PREFIX + ".previousChapter";
    /**
     * action 下一章id
     */
    String PLUGIN_ACTION_NEXT_CHAPTER_ID = PLUGIN_ACTION_ID_PREFIX + ".nextChapter";

    /**
     * action 上一页id
     */
    String PLUGIN_ACTION_PREVIOUS_PAGE_ID = PLUGIN_ACTION_ID_PREFIX + ".previousPage";

    /**
     * action 下一页id
     */
    String PLUGIN_ACTION_NEXT_PAGE_ID = PLUGIN_ACTION_ID_PREFIX + ".nextPage";

    /**
     * action 章节目录id
     */
    String PLUGIN_ACTION_TOGGLE_CHAPTER_LIST_ID = PLUGIN_ACTION_ID_PREFIX + ".toggleChapterList";

    /**
     * action 行内模式显示/隐藏id
     */
    String PLUGIN_ACTION_TOGGLE_READING_MODE_ID = PLUGIN_ACTION_ID_PREFIX + ".toggleReadingMode";

    /**
     * action 返回书架id（正文工具栏与在线搜书工具栏共用）
     */
    String PLUGIN_ACTION_BACK_BOOKSHELF_ID = PLUGIN_ACTION_ID_PREFIX + ".backBookshelf";

    /**
     * action 当前阅读信息id
     */
    String PLUGIN_ACTION_SHOW_BOOK_INFO_ID = PLUGIN_ACTION_ID_PREFIX + ".showBookInfo";

    /**
     * action 刷新书架id
     */
    String PLUGIN_ACTION_REFRESH_BOOKSHELF_ID = PLUGIN_ACTION_ID_PREFIX + ".refreshBookshelf";

    /**
     * action 切换书架视图id
     */
    String PLUGIN_ACTION_TOGGLE_BOOKSHELF_VIEW_ID = PLUGIN_ACTION_ID_PREFIX + ".toggleBookshelfView";

    /**
     * action 在线搜书id
     */
    String PLUGIN_ACTION_OPEN_SEARCH_BOOK_ID = PLUGIN_ACTION_ID_PREFIX + ".openSearchBook";

    /**
     * action 从书架移除id
     */
    String PLUGIN_ACTION_DELETE_BOOK_ID = PLUGIN_ACTION_ID_PREFIX + ".deleteBook";
    
    /**
     * 正文阅读tool bar
     */
    String PLUGIN_TOOL_BAR_ID = PLUGIN_ID_PREFIX + ".bar.textBodyToolbar";

    /**
     * 书架tool bar
     */
    String PLUGIN_BOOKSHELF_TOOL_BAR_ID = PLUGIN_ID_PREFIX + ".bar.bookshelfToolbar";
    
    /**
     * 书架右键菜单
     */
    String PLUGIN_BOOKSHELF_POPUP_ID = PLUGIN_ID_PREFIX + ".popup.bookshelf";

    /**
     * 正文右键菜单（书签 / 笔记）
     */
    String PLUGIN_TEXT_BODY_POPUP_ID = PLUGIN_ID_PREFIX + ".popup.textBody";

    /**
     * 持久化数据
     */
    String PLUGIN__PERSISTENCE_DATA = PLUGIN_ID_PREFIX + ".persistence.data";

    /**
     * 阅读工具窗口名称（与 plugin.xml 中 toolWindow id 一致）
     */
    String PLUGIN_TOOL_WINDOW_NAME = "Legado Reader";

    /**
     * 状态栏组件 id
     */
    String PLUGIN_STATUS_BAR_WIDGET_ID = PLUGIN_ID_PREFIX + ".statusBarWidget";
}
