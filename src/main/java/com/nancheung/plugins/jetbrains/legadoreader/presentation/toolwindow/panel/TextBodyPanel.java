package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBLoadingPanel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.common.Constant;
import com.nancheung.plugins.jetbrains.legadoreader.common.ImageMarkup;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.common.ContextMenuInstaller;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.common.LinkLabels;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.SettingsConfigurable;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.styling.TextBodyStyling;
import com.nancheung.plugins.jetbrains.legadoreader.service.IPaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.service.ImageCacheService;
import lombok.extern.slf4j.Slf4j;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 正文面板组件
 * 负责显示章节内容、工具栏和错误提示
 * <p>
 * 面板正文 = 标题 + 换行 + 章节内容，因此对外暴露「内容偏移 ↔ 文本位置」换算,
 * 分页偏移始终以章节内容为基准，避免各处重复拼接标题长度
 *
 * @author NanCheung
 */
@Slf4j
public class TextBodyPanel extends JBPanel<TextBodyPanel> {

    // ==================== 卡片常量 ====================
    private static final String CARD_CONTENT = "CONTENT";
    private static final String CARD_ERROR = "ERROR";

    /**
     * 正文图片标记，兼容 HTML img 与 legado 的方括号写法
     */
    private static final Pattern IMAGE_PATTERN = ImageMarkup.PATTERN;

    /**
     * 图片占位符：加载失败时保留该字符，保证文档长度稳定
     */
    private static final char IMAGE_PLACEHOLDER = '\u25A1';

    /**
     * 插图显示宽度上限，按约 20 个汉字宽估算，避免图片占满整屏影响阅读
     */
    private static final int MAX_IMAGE_WIDTH_PX = 320;

    /**
     * 插图显示高度上限，避免纵向大图占满整屏
     */
    private static final int MAX_IMAGE_HEIGHT_PX = 240;

    /**
     * 已插入图片在文档中的位置，用于偏移换算补偿
     */
    private final List<Integer> imageOffsets = new ArrayList<>();

    /**
     * 当前文档是否按「显示插图」渲染，用于设置变更后判断是否需要重绘
     */
    private boolean renderedWithBodyImages = true;

    // ==================== UI 组件 ====================
    private final ActionToolbar actionToolbar;
    private final JTextPane textBodyPane;
    private final JBPanel<?> textBodyContentPanel;
    private final CardLayout textBodyContentLayout;
    private final JBLabel errorLabel;

    // ==================== 样式管理器 ====================
    private final TextBodyStyling textBodyStyling;

    private final Project project;

    /**
     * 标题在面板文本中占用的长度（含换行符），用于偏移换算
     */
    private volatile int titleLength;

    /**
     * 当前错误对应的重试动作
     */
    private volatile Runnable retryAction;

    /**
     * 加载态骨架屏：切章时用统一加载动画替代纯文本提示，避免闪白
     */
    private final JBLoadingPanel loadingPanel;

    // ==================== 构造函数 ====================
    public TextBodyPanel(Project project, Disposable parentDisposable) {
        super(new BorderLayout());
        this.project = project;
        this.textBodyStyling = new TextBodyStyling();

        // 1. 顶部工具栏
        ActionManager actionManager = ActionManager.getInstance();
        DefaultActionGroup actionGroup = (DefaultActionGroup) actionManager.getAction(Constant.PLUGIN_TOOL_BAR_ID);
        this.actionToolbar = actionManager.createActionToolbar(Constant.PLUGIN_TOOL_BAR_ID, actionGroup, true);
        this.actionToolbar.setTargetComponent(this);

        JComponent toolbarComponent = actionToolbar.getComponent();
        toolbarComponent.setBorder(JBUI.Borders.empty());
        this.add(toolbarComponent, BorderLayout.NORTH);

        // 2. 中央内容区（使用 CardLayout）
        textBodyContentLayout = new CardLayout();
        textBodyContentPanel = new JBPanel<>(textBodyContentLayout);

        // 2.1 内容卡片：正文
        textBodyPane = new JTextPane();
        textBodyPane.setEditable(false);
        bindEscapeKey();
        ContextMenuInstaller.install(textBodyPane, Constant.PLUGIN_TEXT_BODY_POPUP_ID);
        textBodyContentPanel.add(new JBScrollPane(textBodyPane), CARD_CONTENT);

        // 2.2 错误卡片
        errorLabel = new JBLabel();
        errorLabel.setHorizontalAlignment(SwingConstants.CENTER);
        errorLabel.setForeground(JBColor.GRAY);
        textBodyContentPanel.add(createErrorCard(), CARD_ERROR);

        // 3. 套一层加载面板，切章时显示统一加载态
        loadingPanel = new JBLoadingPanel(new BorderLayout(), parentDisposable);
        loadingPanel.add(textBodyContentPanel, BorderLayout.CENTER);
        this.add(loadingPanel, BorderLayout.CENTER);

        // 默认显示内容
        showContent();
    }

    /**
     * Esc 返回书架
     */
    private void bindEscapeKey() {
        textBodyPane.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "legado.backToBookshelf");
        textBodyPane.getActionMap().put("legado.backToBookshelf", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                CommandBus.getInstance().dispatchAsync(Command.of(project, CommandType.BACK_TO_BOOKSHELF));
            }
        });
    }

    /**
     * 显示加载态
     */
    public void showLoading() {
        showContent();
        loadingPanel.startLoading();
    }

    /**
     * 工具栏组件，供目录 / 书签悬浮框作为弹出锚点
     */
    public JComponent getToolbarComponent() {
        return actionToolbar.getComponent();
    }

    // ==================== UI 创建辅助方法 ====================

    /**
     * 创建错误卡片：具体错误信息 + 重试 + 设置入口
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
        retryButton.addActionListener(e -> {
            Runnable action = retryAction;
            if (action != null) {
                action.run();
            }
        });
        card.add(retryButton, constraints);

        constraints.gridy = 2;
        card.add(createLinkRow(), constraints);

        return wrapCentered(card);
    }

    private JComponent createLinkRow() {
        // 快捷键已在插件设置页内提供，不再单独跳转 IDE 的 Keymap 页面
        JBPanel<?> row = new JBPanel<>(new FlowLayout(FlowLayout.CENTER, JBUI.scale(8), 0));
        row.add(LinkLabels.create("打开设置", () -> ShowSettingsUtil.getInstance()
                .showSettingsDialog(project, SettingsConfigurable.class)));
        return row;
    }

    /**
     * 将组件包装在居中面板中
     */
    private JBPanel<?> wrapCentered(JComponent component) {
        JBPanel<?> wrapper = new JBPanel<>(new GridBagLayout());
        wrapper.add(component);
        return wrapper;
    }

    // ==================== 状态切换方法 ====================

    /**
     * 显示正文内容（隐藏错误与加载态）
     */
    public void showContent() {
        loadingPanel.stopLoading();
        textBodyContentLayout.show(textBodyContentPanel, CARD_CONTENT);
    }

    /**
     * 显示错误提示（隐藏内容与加载态）
     *
     * @param message 具体错误原因
     * @param retry   重试动作，可为 null
     */
    public void showError(String message, Runnable retry) {
        loadingPanel.stopLoading();
        this.retryAction = retry;
        errorLabel.setText("<html><center>" + escapeHtml(message).replace("\n", "<br>") + "</center></html>");
        textBodyContentLayout.show(textBodyContentPanel, CARD_ERROR);
    }

    // ==================== 内容操作方法 ====================

    /**
     * 设置纯文本内容（加载提示、清空等无标题场景）
     */
    public void setText(String text) {
        this.titleLength = 0;
        imageOffsets.clear();
        textBodyPane.setText(nullToEmpty(text));
    }

    /**
     * 设置章节文本
     * 标题可被设置项隐藏；正文中的图片标记会替换为行内图片，占位符始终占 1 个字符,
     * 以保证「内容偏移 → 文档位置」换算在任何加载结果下都成立
     */
    public void setChapterText(String title, String content) {
        PluginSettingsStorage.State state = PluginSettingsStorage.getInstance().getState();
        boolean hideTitle = Boolean.TRUE.equals(state.hideChapterTitle);
        this.titleLength = (hideTitle || title == null || title.isEmpty()) ? 0 : title.length() + 1;
        this.imageOffsets.clear();
        this.renderedWithBodyImages = PluginSettingsStorage.showBodyImage(state);

        textBodyPane.setText("");

        StyledDocument document = textBodyPane.getStyledDocument();
        try {
            if (titleLength > 0) {
                document.insertString(document.getLength(), title + "\n", null);
            }
            appendContent(document, nullToEmpty(content), currentBookUrl(), renderedWithBodyImages);
        } catch (BadLocationException e) {
            log.warn("渲染章节内容失败", e);
            textBodyPane.setText(titleLength == 0 ? nullToEmpty(content) : title + "\n" + nullToEmpty(content));
            imageOffsets.clear();
        }

        textBodyPane.setCaretPosition(0);
    }

    /**
     * 当前文档是否按「显示插图」渲染
     */
    public boolean isRenderedWithBodyImages() {
        return renderedWithBodyImages;
    }

    /**
     * 当前阅读书籍的地址
     * 服务端取插图需要书址，取不到时正文仍可正常显示，只是插图加载不了
     */
    private String currentBookUrl() {
        BookDTO book = ReadingSessionManager.getInstance().getCurrentBook();
        return book == null ? null : book.getBookUrl();
    }

    /**
     * 按图片标记切分内容，文本片段直接插入，图片先占位再异步替换为图标
     */
    private void appendContent(StyledDocument document, String content, String bookUrl, boolean showImages)
            throws BadLocationException {
        Matcher matcher = IMAGE_PATTERN.matcher(content);
        int cursor = 0;

        while (matcher.find()) {
            int textEnd = matcher.start();
            if (textEnd > cursor) {
                document.insertString(document.getLength(), content.substring(cursor, textEnd), null);
            }

            int imageOffset = titleLength + textEnd;
            imageOffsets.add(imageOffset);
            appendImagePlaceholder(document, imageUrlOf(matcher), bookUrl, showImages);

            cursor = matcher.end();
        }

        if (cursor < content.length()) {
            document.insertString(document.getLength(), content.substring(cursor), null);
        }
    }

    /**
     * 取出标记中的图片地址
     * HTML 写法地址在第 1 组，方括号写法在第 2 组，只会有其中一组命中
     */
    private static String imageUrlOf(Matcher matcher) {
        String htmlUrl = matcher.group(1);
        return htmlUrl != null ? htmlUrl : matcher.group(2);
    }

    /**
     * 插入 1 个字符的占位符：显示插图时异步换成图片图标，关闭插图时留空
     * <p>
     * 关闭插图也占 1 个字符，这样「内容偏移 → 文档位置」的换算不受开关影响
     */
    private void appendImagePlaceholder(StyledDocument document, String imageUrl, String bookUrl, boolean showImages) {
        String placeholder = showImages ? String.valueOf(IMAGE_PLACEHOLDER) : " ";

        try {
            document.insertString(document.getLength(), placeholder, null);
            int position = document.getLength() - 1;

            if (!showImages || imageUrl == null || imageUrl.isBlank()
                    || bookUrl == null || bookUrl.isBlank()
                    || ImageMarkup.isInlineDataUri(imageUrl)) {
                // 内联 data URI（如段评图标）应已由 ContentPreparer 整理为行内文本，这里不再请求服务端
                log.debug("跳过插图加载: showImages={}, imageUrl={}, bookUrl={}", showImages, imageUrl, bookUrl);
                return;
            }

            // 缓存键带上书址：同一图片地址在不同书源下可能由服务端解析出不同结果
            String cacheKey = bookUrl + "|" + imageUrl;
            ImageCacheService.getInstance().load(
                    cacheKey,
                    () -> ApiUtil.downloadImage(bookUrl, imageUrl, null),
                    image -> replacePlaceholderWithIcon(document, position, imageUrl, image)
            );
        } catch (BadLocationException e) {
            log.debug("插入图片占位符失败: {}", imageUrl, e);
        }
    }

    /**
     * 加载成功后把占位符原地换成图标；失败时保留占位字符，不改变文档长度
     */
    private void replacePlaceholderWithIcon(StyledDocument document, int position, String imageUrl, BufferedImage image) {
        if (document != textBodyPane.getStyledDocument()
                || position < 0 || position >= document.getLength()) {
            // 章节已切换，丢弃过期回调
            return;
        }

        ImageIcon icon = scaleIcon(image);
        if (icon == null) {
            return;
        }

        SimpleAttributeSet attributes = new SimpleAttributeSet();
        StyleConstants.setIcon(attributes, icon);
        document.setCharacterAttributes(position, 1, attributes, true);
    }

    /**
     * 按宽高上限等比缩放插图
     * 只缩小不放大：原图小于上限时保持原始尺寸，避免小图标被放大成大图
     */
    private ImageIcon scaleIcon(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return new ImageIcon(image);
        }

        IPaginationManager.PaginationContext context = createPaginationContext();
        int panelWidth = context == null ? MAX_IMAGE_WIDTH_PX : context.maxWidth();
        int maxWidth = Math.min(panelWidth, JBUI.scale(MAX_IMAGE_WIDTH_PX));
        int maxHeight = JBUI.scale(MAX_IMAGE_HEIGHT_PX);
        if (maxWidth <= 0 || maxHeight <= 0) {
            return new ImageIcon(image);
        }

        double scale = 1.0;
        if (width > maxWidth) {
            scale = Math.min(scale, (double) maxWidth / width);
        }
        if (height > maxHeight) {
            scale = Math.min(scale, (double) maxHeight / height);
        }
        if (scale >= 1.0) {
            return new ImageIcon(image);
        }

        int scaledWidth = Math.max(1, (int) Math.round(width * scale));
        int scaledHeight = Math.max(1, (int) Math.round(height * scale));
        return new ImageIcon(image.getScaledInstance(scaledWidth, scaledHeight, Image.SCALE_SMOOTH));
    }

    /**
     * 获取正文文本
     */
    public String getText() {
        return textBodyPane.getText();
    }

    /**
     * 当前光标位置对应的章节内容偏移
     */
    public int getCaretContentOffset() {
        return toContentOffset(textBodyPane.getCaretPosition());
    }

    /**
     * 当前选中的文本（用于生成笔记）
     */
    public String getSelectedText() {
        String selected = textBodyPane.getSelectedText();
        return selected == null ? "" : selected.trim();
    }

    /**
     * 章节内容偏移转换为面板文本位置
     * 每个已插入的图片占位符会使文档位置多 1，需要计入补偿
     */
    public int toTextPosition(int contentOffset) {
        int offset = Math.max(0, contentOffset);

        int extra = 0;
        for (int imageOffset : imageOffsets) {
            if (imageOffset - titleLength <= offset) {
                extra++;
            }
        }

        return Math.min(titleLength + offset + extra, textBodyPane.getDocument().getLength());
    }

    /**
     * 面板文本位置转换为章节内容偏移
     */
    public int toContentOffset(int textPosition) {
        return Math.max(0, textPosition - titleLength);
    }

    /**
     * 设置光标位置
     */
    public void setCaretPosition(int position) {
        textBodyPane.setCaretPosition(Math.max(0, Math.min(position, textBodyPane.getDocument().getLength())));
    }

    /**
     * 滚动到指定位置
     */
    public void scrollToPosition(int position) {
        try {
            Rectangle viewRect = textBodyPane.modelToView2D(position).getBounds();
            textBodyPane.scrollRectToVisible(viewRect);
        } catch (javax.swing.text.BadLocationException e) {
            // 忽略无效位置
        }
    }

    /**
     * 请求焦点
     */
    public void requestTextFocus() {
        textBodyPane.requestFocus();
    }

    // ==================== 分页尺寸 ====================

    /**
     * 按当前组件尺寸与字体生成分页上下文
     * 组件尚未布局（宽高为 0）时返回 null，由尺寸变化事件后续补做分页
     */
    public IPaginationManager.PaginationContext createPaginationContext() {
        Font font = textBodyPane.getFont();
        if (font == null) {
            return null;
        }

        FontMetrics metrics = textBodyPane.getFontMetrics(font);
        Insets insets = textBodyPane.getInsets();
        Insets margin = textBodyPane.getMargin();

        int width = textBodyPane.getWidth() - insets.left - insets.right - margin.left - margin.right;
        int height = textBodyPane.getHeight() - insets.top - insets.bottom - margin.top - margin.bottom;

        if (width <= 0 || height <= 0) {
            return null;
        }

        Double multiplier = PluginSettingsStorage.getInstance().getState().textBodyLineHeight;
        double lineSpacing = (multiplier != null && multiplier > 0) ? multiplier : 1.0;
        int lineHeight = Math.max(1, (int) Math.ceil(metrics.getHeight() * lineSpacing));

        // 留出 2px 余量，避免边界像素误差导致意外折行
        return new IPaginationManager.PaginationContext(metrics, width - 2, height, lineHeight);
    }

    // ==================== 样式操作方法 ====================

    /**
     * 应用样式
     */
    public void applyStyle(JBColor fontColor, Font font, double lineHeight) {
        textBodyStyling.apply(textBodyPane, fontColor, font, lineHeight);
    }

    /**
     * 从设置中应用样式
     */
    public void applyStyleFromSettings() {
        textBodyStyling.applyFromSettings(textBodyPane);
    }

    // ==================== 查询方法 ====================

    /**
     * 检查内容是否可见
     */
    public boolean isContentVisible() {
        return this.isVisible();
    }

    /**
     * 获取 ActionToolbar
     */
    public ActionToolbar getActionToolbar() {
        return actionToolbar;
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
