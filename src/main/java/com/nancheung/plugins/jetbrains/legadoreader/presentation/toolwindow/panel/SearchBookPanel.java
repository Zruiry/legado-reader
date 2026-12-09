package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.SearchBookResultDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.SelectBookPayload;
import com.nancheung.plugins.jetbrains.legadoreader.common.Constant;
import com.nancheung.plugins.jetbrains.legadoreader.service.SearchBookService;
import com.nancheung.plugins.jetbrains.legadoreader.service.TrialReadService;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 在线搜书面板
 * 双击结果试读，工具栏提供返回书架与加入书架
 *
 * @author NanCheung
 */
@Slf4j
public class SearchBookPanel extends JBPanel<SearchBookPanel> {

    private final Project project;
    private final JBTextField keywordField;
    private final JBLabel statusLabel;
    private final JBList<SearchBookResultDTO> resultList;
    private final DefaultListModel<SearchBookResultDTO> resultModel = new DefaultListModel<>();

    public SearchBookPanel(Project project) {
        super(new BorderLayout());
        this.project = project;

        // 顶部：关键词 + 搜索按钮 + 工具栏
        keywordField = new JBTextField();
        keywordField.getEmptyText().setText("输入书名或作者后回车搜索");
        keywordField.addActionListener(e -> search());

        AnAction addToBookshelfAction = new AnAction("加入书架", "将选中的书加入阅读服务端书架", null) {
            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                addSelectedToBookshelf();
            }

            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(resultList.getSelectedValue() != null);
            }
        };

        DefaultActionGroup actionGroup = new DefaultActionGroup();
        // 复用正文工具栏的返回书架指令，保证会话清理与面板切换走同一条路径
        actionGroup.add(ActionManager.getInstance().getAction(Constant.PLUGIN_ACTION_BACK_BOOKSHELF_ID));
        actionGroup.add(addToBookshelfAction);

        ActionToolbar toolbar = ActionManager.getInstance()
                .createActionToolbar("LegadoSearchBook", actionGroup, true);
        toolbar.setTargetComponent(this);

        statusLabel = new JBLabel();
        statusLabel.setForeground(JBColor.GRAY);

        JBPanel<?> topPanel = new JBPanel<>(new BorderLayout(JBUI.scale(4), JBUI.scale(4)));
        topPanel.setBorder(JBUI.Borders.empty(4));
        topPanel.add(keywordField, BorderLayout.CENTER);
        topPanel.add(toolbar.getComponent(), BorderLayout.EAST);
        topPanel.add(statusLabel, BorderLayout.SOUTH);
        this.add(topPanel, BorderLayout.NORTH);

        // 结果列表
        resultList = new JBList<>(resultModel);
        resultList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        resultList.setCellRenderer(new SearchResultRenderer());
        resultList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    openSelectedForTrial();
                }
            }
        });
        this.add(new JBScrollPane(resultList), BorderLayout.CENTER);
    }

    /**
     * 聚焦搜索框（切换到本面板时调用）
     */
    public void focusKeyword() {
        keywordField.requestFocusInWindow();
    }

    // ==================== 搜索 ====================

    private void search() {
        String keyword = keywordField.getText();
        if (keyword == null || keyword.isBlank()) {
            statusLabel.setText("请输入搜索关键词");
            return;
        }

        resultModel.clear();
        statusLabel.setText("搜索中...");

        SearchBookService.getInstance().search(
                keyword.trim(),
                this::onResults,
                message -> statusLabel.setText(message)
        );
    }

    private void onResults(List<SearchBookResultDTO> results) {
        resultModel.clear();
        results.forEach(resultModel::addElement);
        statusLabel.setText("共 %d 个结果".formatted(results.size()));
    }

    // ==================== 加入书架 / 试读 ====================

    /**
     * 加入书架
     * 试读中的书转为正式书籍，避免返回书架时被当作试读残留清理
     */
    private void addSelectedToBookshelf() {
        SearchBookResultDTO selected = resultList.getSelectedValue();
        if (selected == null) {
            statusLabel.setText("请先选择一本书");
            return;
        }

        statusLabel.setText("正在加入书架...");

        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.saveBook(toBookDTO(selected));
                TrialReadService.getInstance().promote(selected.getBookUrl());
                ApplicationManager.getApplication().invokeLater(
                        () -> statusLabel.setText("已加入书架：" + selected.getName()));
            } catch (Exception e) {
                log.warn("加入书架失败", e);
                ApplicationManager.getApplication().invokeLater(
                        () -> statusLabel.setText("加入书架失败：" + e.getMessage()));
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 双击试读
     * 服务端的目录与正文接口都要求书籍已入库，因此必须先保存再阅读；
     * 同时标记为试读书籍，返回书架时自动移除，不留在用户书架里
     */
    private void openSelectedForTrial() {
        SearchBookResultDTO selected = resultList.getSelectedValue();
        if (selected == null) {
            return;
        }

        BookDTO book = toBookDTO(selected);
        statusLabel.setText("正在打开...");

        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.saveBook(book);
                TrialReadService.getInstance().markAsTrial(book);
            } catch (Exception e) {
                log.warn("试读前保存书籍失败: {}", book.getName(), e);
                ApplicationManager.getApplication().invokeLater(
                        () -> statusLabel.setText("打开失败：" + e.getMessage()));
                return;
            }

            ApplicationManager.getApplication().invokeLater(() -> {
                statusLabel.setText("正在打开：" + book.getName());
                CommandBus.getInstance().dispatchAsync(Command.of(
                        project,
                        CommandType.SELECT_BOOK,
                        new SelectBookPayload(book, 0)
                ));
            });
        }, AppExecutorUtil.getAppExecutorService());
    }

    private BookDTO toBookDTO(SearchBookResultDTO result) {
        BookDTO book = new BookDTO();
        book.setName(result.getName());
        book.setAuthor(result.getAuthor());
        book.setBookUrl(result.getBookUrl());
        book.setOrigin(result.getOrigin());
        book.setOriginName(result.getOriginName());
        book.setCoverUrl(result.getCoverUrl());
        book.setIntro(result.getIntro());
        book.setKind(result.getKind());
        book.setWordCount(result.getWordCount());
        book.setTocUrl(result.getTocUrl());
        book.setVariable(result.getVariable());
        book.setType(result.getType());
        book.setLatestChapterTitle(result.getLatestChapterTitle());
        book.setTotalChapterNum(result.getTotalChapterNum());
        book.setDurChapterIndex(0);
        book.setDurChapterPos(0);
        return book;
    }

    /**
     * 结果渲染器：书名 + 作者 + 书源 + 最新章节
     */
    private static final class SearchResultRenderer extends DefaultListCellRenderer {

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);

            if (!(value instanceof SearchBookResultDTO result)) {
                return this;
            }

            StringBuilder text = new StringBuilder("<html><b>")
                    .append(escapeHtml(result.getName()))
                    .append("</b> · ")
                    .append(escapeHtml(result.getAuthor()));

            if (result.getOriginName() != null && !result.getOriginName().isBlank()) {
                text.append(" · <font color='#C9A227'>").append(escapeHtml(result.getOriginName())).append("</font>");
            }

            if (result.getLatestChapterTitle() != null && !result.getLatestChapterTitle().isBlank()) {
                text.append("<br><font color='gray'>").append(escapeHtml(result.getLatestChapterTitle())).append("</font>");
            }

            text.append("</html>");
            setText(text.toString());

            return this;
        }

        private String escapeHtml(String text) {
            return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
