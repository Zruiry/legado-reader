package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel;

import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.JumpToChapterPayload;
import lombok.extern.slf4j.Slf4j;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 目录面板
 * 显示章节列表，支持搜索过滤、当前章高亮、已读标记与双击跳转
 * <p>
 * 搜索输入使用 300ms 防抖：过滤是本地操作，防抖只为避免长章节列表在连续输入时反复重建模型
 *
 * @author NanCheung
 */
@Slf4j
public class ChapterListPanel extends JBPanel<ChapterListPanel> {

    /**
     * 搜索输入防抖时长（毫秒）
     */
    private static final int SEARCH_DEBOUNCE_MS = 300;

    private final Project project;
    private final JBTextField searchField;
    private final JBList<BookChapterDTO> chapterList;
    private final DefaultListModel<BookChapterDTO> listModel;
    private final List<BookChapterDTO> allChapters = new ArrayList<>();
    private final Timer searchTimer;

    /**
     * 当前章节在完整列表中的索引，-1 表示未开始阅读
     */
    private volatile int currentChapterIndex = -1;

    public ChapterListPanel(Project project) {
        super(new BorderLayout());
        this.project = project;

        // 搜索框
        searchField = new JBTextField();
        searchField.getEmptyText().setText("搜索章节");
        searchField.setBorder(JBUI.Borders.empty(4));
        this.add(searchField, BorderLayout.NORTH);

        // 章节列表
        listModel = new DefaultListModel<>();
        chapterList = new JBList<>(listModel);
        chapterList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        chapterList.setCellRenderer(new ChapterCellRenderer());
        this.add(new JBScrollPane(chapterList), BorderLayout.CENTER);

        // 搜索防抖
        searchTimer = new Timer(SEARCH_DEBOUNCE_MS, e -> applyFilter());
        searchTimer.setRepeats(false);
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                searchTimer.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                searchTimer.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                searchTimer.restart();
            }
        });

        // 双击跳转
        chapterList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    jumpToSelectedChapter();
                }
            }
        });
    }

    // ==================== 对外接口 ====================

    /**
     * 设置章节列表并定位当前章
     */
    public void setChapters(List<BookChapterDTO> chapters, int currentIndex) {
        this.currentChapterIndex = currentIndex;

        allChapters.clear();
        if (chapters != null) {
            allChapters.addAll(chapters);
        }

        searchField.setText("");
        applyFilter();
        revealCurrentChapter();
    }

    /**
     * 更新当前章节高亮
     */
    public void setCurrentChapterIndex(int index) {
        this.currentChapterIndex = index;
        chapterList.repaint();
    }

    /**
     * 清空目录
     */
    public void clear() {
        currentChapterIndex = -1;
        allChapters.clear();
        searchField.setText("");
        listModel.clear();
    }

    /**
     * 悬浮框聚焦组件：弹出后直接聚焦搜索框，输入即过滤
     */
    public JComponent getFocusComponent() {
        return searchField;
    }

    /**
     * 当前显示的章节数量
     */
    public int getVisibleChapterCount() {
        return listModel.size();
    }

    // ==================== 内部实现 ====================

    private void applyFilter() {
        String keyword = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);

        listModel.clear();
        for (BookChapterDTO chapter : allChapters) {
            if (keyword.isEmpty() || matches(chapter, keyword)) {
                listModel.addElement(chapter);
            }
        }
    }

    private boolean matches(BookChapterDTO chapter, String keyword) {
        String title = chapter.getTitle();
        return title != null && title.toLowerCase(Locale.ROOT).contains(keyword);
    }

    /**
     * 定位并滚动到当前章
     * 悬浮框关闭时列表没有实际尺寸，滚动不生效，因此弹出后需要再调用一次
     */
    public void revealCurrentChapter() {
        if (currentChapterIndex < 0) {
            return;
        }

        for (int i = 0; i < listModel.size(); i++) {
            BookChapterDTO chapter = listModel.get(i);
            if (chapter.getIndex() != null && chapter.getIndex() == currentChapterIndex) {
                chapterList.setSelectedIndex(i);
                chapterList.ensureIndexIsVisible(i);
                return;
            }
        }
    }

    private void jumpToSelectedChapter() {
        BookChapterDTO selected = chapterList.getSelectedValue();
        if (selected == null || selected.getIndex() == null) {
            return;
        }

        log.info("目录跳转到章节: {}", selected.getTitle());
        CommandBus.getInstance().dispatchAsync(Command.of(
                project,
                CommandType.JUMP_TO_CHAPTER,
                new JumpToChapterPayload(selected.getIndex())
        ));
    }

    /**
     * 章节列表渲染器：当前章加粗高亮，已读章节置灰，VIP / 付费章节带角标
     */
    private final class ChapterCellRenderer extends DefaultListCellRenderer {

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);

            if (!(value instanceof BookChapterDTO chapter)) {
                return this;
            }

            StringBuilder text = new StringBuilder(escapeHtml(chapter.getTitle()));
            if (Boolean.TRUE.equals(chapter.getIsVip())) {
                text.append(" <font color='#C9A227'>[VIP]</font>");
            }
            if (Boolean.TRUE.equals(chapter.getIsPay())) {
                text.append(" <font color='#D9534F'>[付费]</font>");
            }
            setText("<html>" + text + "</html>");

            int chapterIndex = chapter.getIndex() != null ? chapter.getIndex() : -1;

            if (chapterIndex == currentChapterIndex) {
                setFont(getFont().deriveFont(Font.BOLD));
                if (!isSelected) {
                    setForeground(JBColor.BLUE);
                }
            } else {
                setFont(getFont().deriveFont(Font.PLAIN));
                if (!isSelected && chapterIndex >= 0 && chapterIndex < currentChapterIndex) {
                    // 已读章节置灰
                    setForeground(JBColor.GRAY);
                }
            }

            return this;
        }

        private String escapeHtml(String text) {
            if (text == null) {
                return "";
            }
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
