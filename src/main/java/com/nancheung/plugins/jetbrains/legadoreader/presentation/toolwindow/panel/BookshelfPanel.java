package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.SelectBookPayload;
import com.nancheung.plugins.jetbrains.legadoreader.common.Constant;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.common.ContextMenuInstaller;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.common.LinkLabels;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.SettingsConfigurable;
import com.nancheung.plugins.jetbrains.legadoreader.service.ChapterCacheService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ImageCacheService;
import lombok.extern.slf4j.Slf4j;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 书架面板组件
 * 提供表格与卡片两种视图，卡片视图带封面、进度与「有新章」角标
 * <p>
 * 两种视图共享同一份数据与选中项，切换时不丢失用户当前关注的书籍
 *
 * @author NanCheung
 */
@Slf4j
public class BookshelfPanel extends JBPanel<BookshelfPanel> {

    // ==================== 卡片常量 ====================
    private static final String CARD_CONTENT = "CONTENT";
    private static final String CARD_ERROR = "ERROR";

    private static final String VIEW_TABLE = "TABLE";
    private static final String VIEW_CARD = "CARD";

    /**
     * 卡片封面显示尺寸
     */
    private static final int COVER_WIDTH = 56;
    private static final int COVER_HEIGHT = 76;

    // ==================== UI 组件 ====================
    private final Project project;
    private final AddressBarPanel<List<BookDTO>> addressBarPanel;
    private final ActionToolbar toolbar;

    private final JBPanel<?> bookshelfContentPanel;
    private final CardLayout bookshelfContentLayout;
    private final JBLabel errorLabel;

    private final JBPanel<?> viewPanel;
    private final CardLayout viewLayout;
    private final JBTable bookshelfTable;
    private final JBList<BookDTO> bookshelfCardList;

    // ==================== 数据模型 ====================
    private final DefaultTableModel bookShelfTableModel =
            new DefaultTableModel(null, new String[]{"name", "current", "new", "author"}) {
                @Override
                public boolean isCellEditable(int row, int column) {
                    return false;
                }
            };

    private final DefaultListModel<BookDTO> bookshelfCardModel = new DefaultListModel<>();

    /**
     * 缩放后的封面缓存，避免每次重绘都重新缩放
     */
    private final Map<String, ImageIcon> coverIconCache = new ConcurrentHashMap<>();

    // ==================== 书架数据 ====================
    private Map<String, BookDTO> bookshelf;
    private static final BiFunction<String, String, String> BOOK_MAP_KEY_FUNC = (author, name) -> author + "#" + name;

    // ==================== 构造函数 ====================
    public BookshelfPanel(Project project) {
        super(new BorderLayout());
        this.project = project;

        // 1. 顶部：地址栏 + 工具栏
        addressBarPanel = new AddressBarPanel<>(ApiUtil::getBookshelf, this::handleBooksLoaded, this::handleLoadFailed);

        ActionManager actionManager = ActionManager.getInstance();
        DefaultActionGroup actionGroup = (DefaultActionGroup) actionManager.getAction(Constant.PLUGIN_BOOKSHELF_TOOL_BAR_ID);
        toolbar = actionManager.createActionToolbar(Constant.PLUGIN_BOOKSHELF_TOOL_BAR_ID, actionGroup, true);
        toolbar.setTargetComponent(this);

        JBPanel<?> northPanel = new JBPanel<>(new BorderLayout());
        northPanel.add(addressBarPanel, BorderLayout.CENTER);
        northPanel.add(toolbar.getComponent(), BorderLayout.EAST);
        this.add(northPanel, BorderLayout.NORTH);

        // 2. 中央内容区（内容 / 错误两张卡片）
        bookshelfContentLayout = new CardLayout();
        bookshelfContentPanel = new JBPanel<>(bookshelfContentLayout);

        // 2.1 内容卡片：表格视图 + 卡片视图
        bookshelfTable = createBookshelfTable();
        bookshelfCardList = createBookshelfCardList();

        viewLayout = new CardLayout();
        viewPanel = new JBPanel<>(viewLayout);
        viewPanel.add(new JBScrollPane(bookshelfTable), VIEW_TABLE);
        viewPanel.add(new JBScrollPane(bookshelfCardList), VIEW_CARD);

        bookshelfContentPanel.add(viewPanel, CARD_CONTENT);

        // 2.2 错误卡片：具体原因 + 重试 + 设置入口
        errorLabel = new JBLabel();
        errorLabel.setHorizontalAlignment(SwingConstants.CENTER);
        errorLabel.setForeground(JBColor.GRAY);
        bookshelfContentPanel.add(createErrorCard(), CARD_ERROR);

        this.add(bookshelfContentPanel, BorderLayout.CENTER);

        // 3. 绑定事件与快捷键
        bindEventListeners();

        // 默认显示内容
        showContent();
        viewLayout.show(viewPanel, VIEW_TABLE);
    }

    // ==================== UI 创建方法 ====================

    private JBTable createBookshelfTable() {
        JBTable table = new JBTable(bookShelfTableModel);
        table.setFillsViewportHeight(true);
        table.setRowSelectionAllowed(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        bindEnterKey(table);
        return table;
    }

    private JBList<BookDTO> createBookshelfCardList() {
        JBList<BookDTO> list = new JBList<>(bookshelfCardModel);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new BookCardRenderer());
        list.setFixedCellHeight(JBUI.scale(COVER_HEIGHT + 12));
        bindEnterKey(list);
        return list;
    }

    /**
     * 创建错误卡片
     */
    private JComponent createErrorCard() {
        JBPanel<?> card = new JBPanel<>(new GridBagLayout());
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.insets = JBUI.insets(4);

        constraints.gridy = 0;
        card.add(errorLabel, constraints);

        constraints.gridy = 1;
        JButton retryButton = new JButton("重试");
        retryButton.addActionListener(e -> addressBarPanel.load());
        card.add(retryButton, constraints);

        constraints.gridy = 2;
        // 快捷键已在插件设置页内提供，不再单独跳转 IDE 的 Keymap 页面
        JBPanel<?> linkRow = new JBPanel<>(new FlowLayout(FlowLayout.CENTER, JBUI.scale(8), 0));
        linkRow.add(LinkLabels.create("打开设置", () -> ShowSettingsUtil.getInstance()
                .showSettingsDialog(project, SettingsConfigurable.class)));
        card.add(linkRow, constraints);

        return wrapCentered(card);
    }

    private JBPanel<?> wrapCentered(JComponent component) {
        JBPanel<?> wrapper = new JBPanel<>(new GridBagLayout());
        wrapper.add(component);
        return wrapper;
    }

    // ==================== 事件绑定 ====================

    private void bindEventListeners() {
        bookshelfTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent evt) {
                if (evt.getClickCount() >= 2) {
                    openBook(readBookFromTable(evt));
                }
            }
        });

        bookshelfCardList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent evt) {
                if (evt.getClickCount() >= 2) {
                    openBook(bookshelfCardList.getSelectedValue());
                }
            }
        });

        // 右键菜单：移除书籍等写操作
        ContextMenuInstaller.install(bookshelfTable, Constant.PLUGIN_BOOKSHELF_POPUP_ID);
        ContextMenuInstaller.install(bookshelfCardList, Constant.PLUGIN_BOOKSHELF_POPUP_ID);
    }

    /**
     * 绑定回车进入阅读，配合列表默认的上下箭头键完成纯键盘操作
     */
    private void bindEnterKey(JComponent component) {
        component.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "legado.openBook");
        component.getActionMap().put("legado.openBook", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openSelectedBook();
            }
        });
    }

    // ==================== 状态与视图切换 ====================

    /**
     * 显示书架内容（隐藏错误）
     */
    public void showContent() {
        bookshelfContentLayout.show(bookshelfContentPanel, CARD_CONTENT);
    }

    /**
     * 在表格视图与卡片视图之间切换，并保持选中项
     */
    public void toggleView() {
        boolean switchToCard = !isCardViewVisible();
        BookDTO selected = currentBook();

        viewLayout.show(viewPanel, switchToCard ? VIEW_CARD : VIEW_TABLE);

        if (switchToCard) {
            selectInCardList(selected);
        } else {
            selectInTable(selected);
        }
    }

    private boolean isCardViewVisible() {
        return bookshelfCardList.isShowing();
    }

    // ==================== 回调处理 ====================

    private void handleBooksLoaded(List<BookDTO> books) {
        if (books == null) {
            handleLoadFailed("服务端返回的书架数据为空。");
            return;
        }

        // 服务端可能已切换，丢弃上一服务端的章节与封面缓存
        ChapterCacheService.getInstance().clear();
        coverIconCache.clear();

        this.bookshelf = books.stream()
                .filter(book -> book.getAuthor() != null && book.getName() != null)
                .collect(Collectors.toMap(
                        book -> BOOK_MAP_KEY_FUNC.apply(book.getAuthor(), book.getName()),
                        Function.identity(),
                        (a, b) -> b
                ));

        setBookshelfUI(books);
    }

    private void handleLoadFailed(String message) {
        errorLabel.setText("<html><center>" + escapeHtml(message).replace("\n", "<br>") + "</center></html>");
        bookshelfContentLayout.show(bookshelfContentPanel, CARD_ERROR);
    }

    // ==================== 数据渲染 ====================

    private void setBookshelfUI(List<BookDTO> books) {
        // 必须走模型 API 清空：直接清 dataVector 不会通知表格，残留的选中行会越界
        bookShelfTableModel.setRowCount(0);

        books.stream().map(book -> {
            Vector<String> row = new Vector<>();
            row.add(nullToEmpty(book.getName()));
            row.add(nullToEmpty(book.getDurChapterTitle()));
            row.add(nullToEmpty(book.getLatestChapterTitle()));
            row.add(nullToEmpty(book.getAuthor()));
            return row;
        }).forEach(bookShelfTableModel::addRow);

        bookshelfCardModel.clear();
        books.forEach(bookshelfCardModel::addElement);

        showContent();
    }

    // ==================== 打开书籍 ====================

    private void openSelectedBook() {
        openBook(bookFromActiveView());
    }

    private BookDTO bookFromActiveView() {
        return isCardViewVisible() ? bookshelfCardList.getSelectedValue() : bookFromTableSelection();
    }

    private BookDTO bookFromTableSelection() {
        int row = bookshelfTable.getSelectedRow();
        if (row < 0 || row >= bookShelfTableModel.getRowCount()) {
            return null;
        }
        return getBook(
                String.valueOf(bookShelfTableModel.getValueAt(row, 3)),
                String.valueOf(bookShelfTableModel.getValueAt(row, 0))
        );
    }

    private BookDTO readBookFromTable(MouseEvent evt) {
        int row = bookshelfTable.rowAtPoint(evt.getPoint());
        if (row < 0) {
            return null;
        }
        bookshelfTable.setRowSelectionInterval(row, row);
        return getBook(
                String.valueOf(bookShelfTableModel.getValueAt(row, 3)),
                String.valueOf(bookShelfTableModel.getValueAt(row, 0))
        );
    }

    private void openBook(BookDTO book) {
        if (book == null) {
            log.debug("未选中书籍，忽略打开请求");
            return;
        }

        int chapterIndex = book.getDurChapterIndex() != null ? book.getDurChapterIndex() : 0;
        CommandBus.getInstance().dispatchAsync(Command.of(
                project,
                CommandType.SELECT_BOOK,
                new SelectBookPayload(book, chapterIndex)
        ));
    }

    private BookDTO getBook(String author, String name) {
        if (bookshelf == null) {
            return null;
        }
        return bookshelf.get(BOOK_MAP_KEY_FUNC.apply(author, name));
    }

    private BookDTO currentBook() {
        return bookFromActiveView();
    }

    private void selectInTable(BookDTO book) {
        if (book == null) {
            return;
        }
        for (int row = 0; row < bookShelfTableModel.getRowCount(); row++) {
            if (String.valueOf(bookShelfTableModel.getValueAt(row, 0)).equals(nullToEmpty(book.getName()))) {
                bookshelfTable.setRowSelectionInterval(row, row);
                return;
            }
        }
    }

    private void selectInCardList(BookDTO book) {
        if (book == null) {
            return;
        }
        for (int i = 0; i < bookshelfCardModel.size(); i++) {
            BookDTO candidate = bookshelfCardModel.get(i);
            if (nullToEmpty(candidate.getName()).equals(nullToEmpty(book.getName()))
                    && nullToEmpty(candidate.getAuthor()).equals(nullToEmpty(book.getAuthor()))) {
                bookshelfCardList.setSelectedIndex(i);
                bookshelfCardList.ensureIndexIsVisible(i);
                return;
            }
        }
    }

    // ==================== 公共接口方法 ====================

    /**
     * 当前选中的书籍，供右键菜单动作使用
     *
     * @return 选中书籍，未选中时返回 null
     */
    public BookDTO getSelectedBook() {
        return bookFromActiveView();
    }

    /**
     * 初始化地址历史记录
     * 在 ToolWindow 首次显示时调用
     */
    public void initAddressHistory() {
        addressBarPanel.refreshHistory();
    }

    /**
     * 刷新书架
     */
    public void refreshBookshelf() {
        addressBarPanel.load();
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ==================== 卡片渲染器 ====================

    /**
     * 书籍卡片渲染器：封面 + 书名/作者 + 阅读进度 + 「有新章」角标
     */
    private final class BookCardRenderer extends JBPanel<BookCardRenderer> implements ListCellRenderer<BookDTO> {

        private final JBLabel coverLabel = new JBLabel();
        private final JBLabel titleLabel = new JBLabel();
        private final JBLabel authorLabel = new JBLabel();
        private final JBLabel badgeLabel = new JBLabel();
        private final JProgressBar progressBar = new JProgressBar(0, 100);

        private BookCardRenderer() {
            super(new BorderLayout(JBUI.scale(8), 0));
            setBorder(JBUI.Borders.empty(4, 6));
            setOpaque(true);

            coverLabel.setPreferredSize(JBUI.size(COVER_WIDTH, COVER_HEIGHT));
            coverLabel.setHorizontalAlignment(SwingConstants.CENTER);
            coverLabel.setForeground(JBColor.GRAY);
            add(coverLabel, BorderLayout.WEST);

            titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD));
            authorLabel.setForeground(JBColor.GRAY);
            badgeLabel.setForeground(JBColor.BLUE);

            progressBar.setPreferredSize(JBUI.size(-1, 6));
            progressBar.setBorderPainted(false);

            JBPanel<?> info = new JBPanel<>(new GridBagLayout());
            GridBagConstraints constraints = new GridBagConstraints();
            constraints.gridx = 0;
            constraints.weightx = 1;
            constraints.fill = GridBagConstraints.HORIZONTAL;
            constraints.anchor = GridBagConstraints.WEST;

            constraints.gridy = 0;
            info.add(titleLabel, constraints);

            constraints.gridy = 1;
            info.add(authorLabel, constraints);

            constraints.gridy = 2;
            constraints.insets = JBUI.insetsTop(4);
            info.add(progressBar, constraints);

            constraints.gridy = 3;
            constraints.fill = GridBagConstraints.NONE;
            info.add(badgeLabel, constraints);

            add(info, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends BookDTO> list, BookDTO book, int index,
                                                     boolean isSelected, boolean cellHasFocus) {
            Color background = isSelected ? list.getSelectionBackground() : list.getBackground();
            setBackground(background);
            infoBackground(background);

            titleLabel.setForeground(isSelected ? list.getSelectionForeground() : list.getForeground());

            titleLabel.setText(nullToEmpty(book.getName()));
            authorLabel.setText(nullToEmpty(book.getAuthor()));

            ImageIcon cover = coverIcon(book);
            coverLabel.setIcon(cover);
            coverLabel.setText(cover == null ? "封面" : "");

            progressBar.setValue(readProgressPercent(book));

            badgeLabel.setText(hasNewChapter(book) ? "有新章" : " ");

            return this;
        }

        private void infoBackground(Color background) {
            setOpaque(true);
            for (Component component : getComponents()) {
                if (component instanceof JProgressBar) {
                    // 进度条需保留自身配色，否则会与列表底色融为一体
                    continue;
                }
                component.setBackground(background);
                if (component instanceof JComponent jComponent) {
                    for (Component child : jComponent.getComponents()) {
                        if (!(child instanceof JProgressBar)) {
                            child.setBackground(background);
                        }
                    }
                }
            }
        }

        /**
         * 读取封面：命中缓存直接返回；未命中触发后台下载，加载完成后重绘列表
         */
        private ImageIcon coverIcon(BookDTO book) {
            String path = resolveCoverPath(book);
            if (path == null || path.isBlank()) {
                return null;
            }

            ImageIcon cached = coverIconCache.get(path);
            if (cached != null) {
                return cached;
            }

            BufferedImage image = ImageCacheService.getInstance().getCachedImage(path);
            if (image != null) {
                ImageIcon icon = new ImageIcon(image.getScaledInstance(COVER_WIDTH, COVER_HEIGHT, Image.SCALE_SMOOTH));
                coverIconCache.put(path, icon);
                return icon;
            }

            ImageCacheService.getInstance().load(
                    path,
                    () -> ApiUtil.downloadCover(path),
                    loaded -> {
                        freshCoverCache(path, loaded);
                        bookshelfCardList.repaint();
                    }
            );
            return null;
        }

        private void freshCoverCache(String path, BufferedImage image) {
            coverIconCache.put(path,
                    new ImageIcon(image.getScaledInstance(COVER_WIDTH, COVER_HEIGHT, Image.SCALE_SMOOTH)));
        }

        private String resolveCoverPath(BookDTO book) {
            if (book.getCustomCoverUrl() != null && !book.getCustomCoverUrl().isBlank()) {
                return book.getCustomCoverUrl();
            }
            return book.getCoverUrl();
        }

        private int readProgressPercent(BookDTO book) {
            int total = book.getTotalChapterNum() != null ? book.getTotalChapterNum() : 0;
            int current = book.getDurChapterIndex() != null ? book.getDurChapterIndex() : 0;

            if (total <= 0) {
                return 0;
            }
            return Math.min(100, (int) ((long) current * 100 / total));
        }

        private boolean hasNewChapter(BookDTO book) {
            String latest = book.getLatestChapterTitle();
            String read = book.getDurChapterTitle();
            return latest != null && !latest.equals(read);
        }
    }
}
