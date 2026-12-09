package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel;

import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.JumpToChapterPayload;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.storage.BookmarkStorage;
import lombok.extern.slf4j.Slf4j;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * 书签与笔记面板
 * 双击跳转到书签位置，Delete 键删除选中的书签
 *
 * @author NanCheung
 */
@Slf4j
public class BookmarkListPanel extends JBPanel<BookmarkListPanel> {

    private final Project project;
    private final JBList<BookmarkStorage.Bookmark> bookmarkList;
    private final DefaultListModel<BookmarkStorage.Bookmark> listModel = new DefaultListModel<>();

    public BookmarkListPanel(Project project) {
        super(new BorderLayout());
        this.project = project;

        bookmarkList = new JBList<>(listModel);
        bookmarkList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        bookmarkList.setCellRenderer(new BookmarkCellRenderer());

        bookmarkList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    jumpToSelected();
                }
            }
        });

        bookmarkList.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_DELETE) {
                    deleteSelected();
                }
            }
        });

        this.add(new JBScrollPane(bookmarkList), BorderLayout.CENTER);
    }

    /**
     * 悬浮框聚焦组件：聚焦列表以支持双击跳转与 Delete 删除
     */
    public JComponent getFocusComponent() {
        return bookmarkList;
    }

    /**
     * 重新加载当前书籍的书签
     */
    public void refresh() {
        BookmarkStorage.Bookmark selected = bookmarkList.getSelectedValue();
        listModel.clear();

        BookDTO book = ReadingSessionManager.getInstance().getCurrentBook();
        if (book == null) {
            return;
        }

        for (BookmarkStorage.Bookmark bookmark : BookmarkStorage.getInstance().getBookmarks(book.getBookUrl())) {
            listModel.addElement(bookmark);
        }

        if (selected != null) {
            for (int i = 0; i < listModel.size(); i++) {
                BookmarkStorage.Bookmark candidate = listModel.get(i);
                if (candidate.chapterIndex == selected.chapterIndex && candidate.offset == selected.offset) {
                    bookmarkList.setSelectedIndex(i);
                    break;
                }
            }
        }
    }

    /**
     * 在当前阅读位置添加书签
     *
     * @param note 笔记内容，可为空
     * @return 是否添加成功
     */
    public boolean addBookmarkAtCurrentPosition(String note) {
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null || session.book() == null) {
            log.debug("没有阅读会话，无法添加书签");
            return false;
        }

        BookmarkStorage.Bookmark bookmark = new BookmarkStorage.Bookmark();
        bookmark.bookUrl = session.book().getBookUrl();
        bookmark.bookName = session.book().getName();
        bookmark.chapterIndex = session.currentChapterIndex();
        bookmark.chapterTitle = session.getCurrentChapter() != null ? session.getCurrentChapter().getTitle() : "";
        bookmark.offset = ReadingSessionManager.getInstance().getCaretOffset();
        bookmark.note = note != null ? note : "";

        BookmarkStorage.getInstance().add(bookmark);
        refresh();

        log.info("已添加书签：{} 第 {} 章 偏移 {}", bookmark.bookName, bookmark.chapterIndex, bookmark.offset);
        return true;
    }

    private void jumpToSelected() {
        BookmarkStorage.Bookmark bookmark = bookmarkList.getSelectedValue();
        if (bookmark == null) {
            return;
        }

        // 跳转需携带偏移，保证定位到书签所在字符而不是章节开头
        CommandBus.getInstance().dispatchAsync(Command.of(
                project,
                CommandType.JUMP_TO_CHAPTER,
                new JumpToChapterPayload(bookmark.chapterIndex, bookmark.offset)
        ));
    }

    private void deleteSelected() {
        BookmarkStorage.Bookmark bookmark = bookmarkList.getSelectedValue();
        if (bookmark == null) {
            return;
        }

        BookmarkStorage.getInstance().remove(bookmark);
        refresh();
    }

    /**
     * 书签列表渲染器：章节标题 + 偏移，带笔记时追加笔记摘要
     */
    private static final class BookmarkCellRenderer extends DefaultListCellRenderer {

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);

            if (!(value instanceof BookmarkStorage.Bookmark bookmark)) {
                return this;
            }

            StringBuilder text = new StringBuilder("<html>");
            text.append("第 ").append(bookmark.chapterIndex + 1).append(" 章");
            if (bookmark.chapterTitle != null && !bookmark.chapterTitle.isBlank()) {
                text.append(" · ").append(escapeHtml(bookmark.chapterTitle));
            }

            if (bookmark.hasNote()) {
                String note = bookmark.note.length() > 30 ? bookmark.note.substring(0, 30) + "..." : bookmark.note;
                text.append("<br><font color='#C9A227'>").append(escapeHtml(note)).append("</font>");
            }

            text.append("</html>");
            setText(text.toString());

            if (!isSelected) {
                setForeground(bookmark.hasNote() ? JBColor.foreground() : JBColor.GRAY);
            }

            return this;
        }

        private String escapeHtml(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
