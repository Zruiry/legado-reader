package com.nancheung.plugins.jetbrains.legadoreader.presentation.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ColorPanel;
import com.intellij.ui.IdeBorderFactory;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.*;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.ReplaceRuleDTO;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.components.CustomParamTablePanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.components.ShortcutPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.settings.validation.ValidationResult;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReplaceRuleService;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import com.nancheung.plugins.jetbrains.legadoreader.storage.ReadingStatsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.text.DefaultFormatter;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * 设置面板 - 纯 UI 组件
 * 职责：渲染 UI、绑定事件、显示验证状态
 * 不持有业务逻辑
 * <p>
 * 按「外观 / 阅读 / 网络 / 高级」分组，避免设置项平铺导致的查找成本
 *
 * @author NanCheung
 */
@Slf4j
public class SettingsPanel {

    // ==================== 常量 ====================
    /**
     * 书源导出文件名
     */
    private static final String EXPORT_FILE_NAME = "legado-book-sources.json";

    private static final String FONT_PREVIEW_TEXT = """
            字体预览 Font Preview
            
            Designed to provide inspiration and improve productivity during the coding process.
            
            Legado Reader是 开源阅读APP 的Jetbrains IDE插件版，旨在随时随地在IDE中进行阅读，为编码过程带来灵感和效率的提升。
            """;

    // ViewModel 引用
    private final SettingsViewModel viewModel;

    // ==================== 根面板 ====================
    private final JBPanel<?> rootPanel;

    // 子组件（不暴露给外部）
    private final CustomParamTablePanel customParamTablePanel;
    private final ShortcutPanel shortcutPanel;
    private JBCheckBox enableErrorLogCheckBox;
    private JBCheckBox enableInLineModelCheckBox;
    private JSpinner inlineCharsPerLineSpinner;
    private JBCheckBox hideChapterTitleCheckBox;
    private JBCheckBox enableBodyImageCheckBox;
    private JBCheckBox enableReplaceRuleCheckBox;
    private JBCheckBox enableWindowSyncCheckBox;
    private JSpinner progressSyncOffsetSpinner;

    // ==================== 阅读界面设置组件 ====================
    private ColorPanel fontColorButton;
    private JBCheckBox customBackgroundCheckBox;
    private ColorPanel backgroundColorButton;
    private ComboBox<String> fontNameComboBox;
    private JSpinner fontSizeSpinner;
    private JSpinner lineHeightSpinner;
    private JSpinner paragraphSpacingSpinner;
    private JSpinner firstLineIndentSpinner;
    private ComboBox<String> alignmentComboBox;
    private JTextPane fontPreviewPane;

    // ==================== 书源与规则组件 ====================
    private JButton reloadRulesButton;
    private JBLabel ruleStatusLabel;
    private JBTextField testInputField;
    private JButton testRuleButton;
    private JBLabel testResultLabel;
    private JBLabel statsLabel;

    /**
     * 书源与规则分组：替换规则开关、规则加载与本地净化测试、书源导入导出
     */
    @NotNull
    private JPanel createRulePanel() {
        JButton importSourcesButton = new JButton("导入书源");
        importSourcesButton.setToolTipText("从 JSON 文件导入书源到阅读服务端");
        importSourcesButton.addActionListener(e -> importBookSources());

        JButton exportSourcesButton = new JButton("导出书源");
        exportSourcesButton.setToolTipText("把服务端书源导出为 JSON 文件");
        exportSourcesButton.addActionListener(e -> exportBookSources());

        JPanel panel = FormBuilder.createFormBuilder()
                .setVerticalGap(JBUI.scale(5))
                .addComponent(enableReplaceRuleCheckBox, JBUI.scale(5))
                .addLabeledComponent(new JBLabel("服务端规则:"), row(reloadRulesButton, ruleStatusLabel), false)
                .addLabeledComponent(new JBLabel("净化测试:"), row(testInputField, testRuleButton), false)
                .addComponent(testResultLabel, JBUI.scale(5))
                .addLabeledComponent(new JBLabel("书源:"), row(importSourcesButton, exportSourcesButton), false)
                .getPanel();

        panel.setBorder(IdeBorderFactory.createTitledBorder("书源与规则"));

        return panel;
    }

    private void reloadRules() {
        reloadRulesButton.setEnabled(false);
        ruleStatusLabel.setText("加载中...");

        CompletableFuture
                .supplyAsync(() -> ReplaceRuleService.getInstance().refresh(),
                        AppExecutorUtil.getAppExecutorService())
                .whenComplete((count, error) -> ApplicationManager.getApplication().invokeLater(() -> {
                    reloadRulesButton.setEnabled(true);
                    ruleStatusLabel.setText(error != null
                            ? "加载失败：" + error.getMessage()
                            : "已加载 " + count + " 条");
                }));
    }

    /**
     * 本地净化测试：先给出插件实际会应用的结果，再与服务端对照
     * <p>
     * 本地结果就是正文渲染时使用的结果，服务端结果仅作校验——
     * 两者不一致说明本地规则引擎与服务端存在偏差
     */
    private void testLocalReplace() {
        String text = testInputField.getText();
        if (text == null || text.isEmpty()) {
            testResultLabel.setText("");
            return;
        }

        ReplaceRuleService service = ReplaceRuleService.getInstance();
        String result = service.apply(text);
        testResultLabel.setText(truncate(result));
        compareWithServer(service, text, result);
    }

    /**
     * 与服务端对照单条规则的处理结果
     * <p>
     * 接口只能提交一条规则，因此仅在恰好一条规则生效时对照；对照失败只记日志，不打扰用户
     */
    private void compareWithServer(ReplaceRuleService service, String text, String localResult) {
        List<ReplaceRuleDTO> rules = service.getActiveRules();
        if (!service.isEnabled() || rules.size() != 1) {
            return;
        }

        ReplaceRuleDTO rule = rules.getFirst();
        CompletableFuture
                .supplyAsync(() -> service.testRule(rule, text), AppExecutorUtil.getAppExecutorService())
                .thenAccept(serverResult -> ApplicationManager.getApplication().invokeLater(() -> {
                    if (serverResult == null || serverResult.equals(localResult)) {
                        return;
                    }
                    testResultLabel.setText(truncate(localResult)
                            + "（与服务端不一致，服务端为：" + truncate(serverResult) + "）");
                }))
                .exceptionally(e -> {
                    log.debug("服务端规则对照失败", e);
                    return null;
                });
    }

    /**
     * 从本地 JSON 文件导入书源
     */
    private void importBookSources() {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, false, false, false, false, false);
        descriptor.setTitle("选择书源 JSON 文件");

        VirtualFile file = FileChooser.chooseFile(descriptor, null, null);
        if (file == null) {
            return;
        }

        String json;
        try {
            json = VfsUtilCore.loadText(file);
        } catch (IOException e) {
            Messages.showErrorDialog("读取文件失败：" + e.getMessage(), "导入书源");
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.saveBookSources(json);
                ApplicationManager.getApplication().invokeLater(
                        () -> Messages.showInfoMessage("书源已导入。", "导入书源"));
            } catch (Exception e) {
                log.warn("导入书源失败", e);
                ApplicationManager.getApplication().invokeLater(
                        () -> Messages.showErrorDialog("导入失败：" + e.getMessage(), "导入书源"));
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 把服务端书源导出到本地 JSON 文件
     */
    private void exportBookSources() {
        CompletableFuture
                .supplyAsync(ApiUtil::getBookSources, AppExecutorUtil.getAppExecutorService())
                .whenComplete((json, error) -> ApplicationManager.getApplication().invokeLater(() -> {
                    if (error != null || json == null || json.isBlank()) {
                        Messages.showErrorDialog(
                                "获取书源失败：" + (error != null ? error.getMessage() : "服务端未返回数据"),
                                "导出书源");
                        return;
                    }
                    saveSourcesToFile(json);
                }));
    }

    private void saveSourcesToFile(String json) {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(false, true, false, false, false, false);
        descriptor.setTitle("选择书源保存目录");

        VirtualFile directory = FileChooser.chooseFile(descriptor, null, null);
        if (directory == null) {
            return;
        }

        VirtualFile existing = directory.findChild(EXPORT_FILE_NAME);
        if (existing != null && Messages.showYesNoDialog(
                "目录下已存在 " + EXPORT_FILE_NAME + "，是否覆盖？",
                "导出书源", Messages.getWarningIcon()) != Messages.YES) {
            return;
        }

        try {
            ApplicationManager.getApplication().runWriteAction(() -> {
                try {
                    VirtualFile target = existing != null
                            ? existing
                            : directory.createChildData(this, EXPORT_FILE_NAME);
                    VfsUtil.saveText(target, json);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            Messages.showInfoMessage("书源已导出到 " + directory.getPath() + "/" + EXPORT_FILE_NAME, "导出书源");
        } catch (UncheckedIOException e) {
            log.warn("写入书源文件失败", e);
            Messages.showErrorDialog("写入文件失败：" + e.getCause().getMessage(), "导出书源");
        }
    }

    public SettingsPanel(SettingsViewModel viewModel) {
        this.viewModel = viewModel;

        // 1. 创建子组件
        this.customParamTablePanel = new CustomParamTablePanel();
        this.shortcutPanel = new ShortcutPanel();
        createComponents();

        // 2. 构建布局
        this.rootPanel = createRootPanel();

        // 3. 绑定双向数据
        bindToViewModel();

        // 4. 监听验证结果
        viewModel.addValidationListener(this::onValidationResult);
    }

    public JComponent getComponent() {
        return rootPanel;
    }

    /**
     * 刷新 UI（从 ViewModel 重新读取）
     */
    public void refresh() {
        customParamTablePanel.setItems(viewModel.getCustomParams());

        // 先补齐颜色控件，再设置字体系列，避免下拉框变更事件读取到空颜色
        fontColorButton.setSelectedColor(viewModel.getFontColor());
        customBackgroundCheckBox.setSelected(viewModel.getBackgroundColor() != null);
        backgroundColorButton.setSelectedColor(viewModel.getBackgroundColor() != null
                ? viewModel.getBackgroundColor()
                : getDefaultBackground());

        fontNameComboBox.setSelectedItem(viewModel.getFontName());
        fontSizeSpinner.setValue(viewModel.getFontSize());
        lineHeightSpinner.setValue(viewModel.getLineHeight());

        paragraphSpacingSpinner.setValue(viewModel.getParagraphSpacing());
        firstLineIndentSpinner.setValue(viewModel.getFirstLineIndent());
        alignmentComboBox.setSelectedItem(viewModel.getAlignment());
        hideChapterTitleCheckBox.setSelected(viewModel.isHideChapterTitle());
        enableBodyImageCheckBox.setSelected(viewModel.isEnableBodyImage());
        enableWindowSyncCheckBox.setSelected(viewModel.isEnableWindowSync());

        enableErrorLogCheckBox.setSelected(viewModel.isEnableErrorLog());
        enableInLineModelCheckBox.setSelected(viewModel.isEnableInLineMode());
        inlineCharsPerLineSpinner.setValue(viewModel.getInlineCharsPerLine());
        enableReplaceRuleCheckBox.setSelected(viewModel.isEnableReplaceRule());
        progressSyncOffsetSpinner.setValue(viewModel.getProgressSyncOffset());

        updateBackgroundEnabled();
        updateFontPreview();
        refreshStats();
    }

    // ==================== 组件创建方法 ====================

    private void createComponents() {
        createGeneralSettingsComponents();
        createRuleComponents();
        createReadingInterfaceComponents();
    }

    private void createGeneralSettingsComponents() {
        enableErrorLogCheckBox = new JBCheckBox("开启异常日志");
        enableErrorLogCheckBox.setToolTipText("报错时输出详细异常堆栈，便于定位问题");

        enableInLineModelCheckBox = new JBCheckBox("开启行内阅读模式");
        enableInLineModelCheckBox.setToolTipText("在代码行后显示章节内容，鼠标中键双击可临时隐藏");

        inlineCharsPerLineSpinner = createSpinner(
                PluginSettingsStorage.DEFAULT_INLINE_CHARS_PER_LINE,
                PluginSettingsStorage.MIN_INLINE_CHARS_PER_LINE,
                PluginSettingsStorage.MAX_INLINE_CHARS_PER_LINE,
                1,
                "0");
        inlineCharsPerLineSpinner.setToolTipText(
                "行内阅读每次翻页显示的字数，字数越多单行越长");

        hideChapterTitleCheckBox = new JBCheckBox("隐藏章节标题");
        hideChapterTitleCheckBox.setToolTipText("正文区只显示章节内容，不显示标题行");

        enableBodyImageCheckBox = new JBCheckBox("显示正文插图");
        enableBodyImageCheckBox.setToolTipText("关闭后正文只显示文字，不再请求插图，段评数量一并隐藏");

        enableReplaceRuleCheckBox = new JBCheckBox("启用替换规则净化正文");
        enableReplaceRuleCheckBox.setToolTipText("按阅读服务端的替换规则先处理正文，再分页显示");

        enableWindowSyncCheckBox = new JBCheckBox("多窗口阅读进度同步");
        enableWindowSyncCheckBox.setToolTipText(
                "开启后翻页与阅读位置在多个 IDE 窗口间同步，新打开的阅读窗口直接回到当前章节与位置");

        progressSyncOffsetSpinner = createSpinner(
                PluginSettingsStorage.DEFAULT_PROGRESS_SYNC_OFFSET,
                PluginSettingsStorage.MIN_PROGRESS_SYNC_OFFSET,
                PluginSettingsStorage.MAX_PROGRESS_SYNC_OFFSET,
                PluginSettingsStorage.PROGRESS_SYNC_OFFSET_STEP,
                "0");
        progressSyncOffsetSpinner.setToolTipText(
                "微调同步给阅读 APP 的定位字符偏移：正值让 APP 打开时原阅读段落更靠上，负值更靠下");
    }

    private void createRuleComponents() {
        reloadRulesButton = new JButton("刷新规则");
        reloadRulesButton.setToolTipText("从阅读服务端重新拉取替换规则");
        reloadRulesButton.addActionListener(e -> reloadRules());

        ruleStatusLabel = grayHint("未加载");

        testInputField = new JBTextField();
        testInputField.setColumns(18);
        testInputField.getEmptyText().setText("输入一段文本验证净化效果");

        testRuleButton = new JButton("测试");
        testRuleButton.addActionListener(e -> testLocalReplace());

        testResultLabel = new JBLabel();
    }

    private void createReadingInterfaceComponents() {
        fontColorButton = new ColorPanel();

        customBackgroundCheckBox = new JBCheckBox("自定义正文背景色");
        customBackgroundCheckBox.setToolTipText("关闭时跟随 IDE 主主题背景");

        backgroundColorButton = new ColorPanel();
        backgroundColorButton.setSelectedColor(getDefaultBackground());

        fontNameComboBox = createFontNameComboBox();
        fontSizeSpinner = createFontSizeSpinner();
        lineHeightSpinner = createLineHeightSpinner();
        paragraphSpacingSpinner = createSpinner(0, 0, 200, 1, "0");
        firstLineIndentSpinner = createSpinner(0, 0, 200, 1, "0");

        alignmentComboBox = new ComboBox<>(PluginSettingsStorage.TEXT_ALIGNMENT_OPTIONS.toArray(new String[0]));

        fontPreviewPane = createFontPreviewPane();
    }

    @NotNull
    private ComboBox<String> createFontNameComboBox() {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        String[] fontNames = Arrays.stream(ge.getAllFonts()).map(Font::getFontName).toArray(String[]::new);
        Arrays.sort(fontNames);

        ComboBox<String> comboBox = new ComboBox<>(fontNames);
        Dimension size = JBUI.size(200, 25);
        comboBox.setPreferredSize(size);
        comboBox.setMinimumSize(size);

        // 展示字体自身样式
        comboBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value,
                                                          int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof String fontName) {
                    setFont(new Font(fontName, Font.PLAIN, getFont().getSize()));
                }
                return this;
            }
        });

        return comboBox;
    }

    @NotNull
    private JSpinner createFontSizeSpinner() {
        return createSpinner(0, 0, 100, 1, "0");
    }

    @NotNull
    private JSpinner createLineHeightSpinner() {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(1.5, 0.5, 3.0, 0.1));
        Dimension size = JBUI.size(80, 25);
        spinner.setPreferredSize(size);
        spinner.setMinimumSize(size);
        spinner.setEditor(new JSpinner.NumberEditor(spinner, "0.0"));

        configureSpinnerFormatter(spinner);

        return spinner;
    }

    @NotNull
    private JSpinner createSpinner(int value, int min, int max, int step, String pattern) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, min, max, step));
        Dimension size = JBUI.size(80, 25);
        spinner.setPreferredSize(size);
        spinner.setMinimumSize(size);
        spinner.setEditor(new JSpinner.NumberEditor(spinner, pattern));

        configureSpinnerFormatter(spinner);

        return spinner;
    }

    private void configureSpinnerFormatter(JSpinner spinner) {
        JSpinner.DefaultEditor editor = (JSpinner.DefaultEditor) spinner.getEditor();
        if (editor.getTextField().getFormatter() instanceof DefaultFormatter formatter) {
            formatter.setAllowsInvalid(false);
            formatter.setCommitsOnValidEdit(true);
        }
    }

    /**
     * 快捷键分组：插件自身的动作快捷键在此直接设置，无需再跳转 IDE 的 Keymap 页面
     */
    @NotNull
    private JPanel createShortcutGroupPanel() {
        JBPanel<?> panel = new JBPanel<>(new BorderLayout());
        panel.setBorder(IdeBorderFactory.createTitledBorder("快捷键"));
        panel.add(shortcutPanel, BorderLayout.CENTER);
        return panel;
    }

    /**
     * 快捷键面板，供设置页在应用 / 重置时同步
     */
    public ShortcutPanel getShortcutPanel() {
        return shortcutPanel;
    }

    @NotNull
    private JTextPane createFontPreviewPane() {
        JTextPane pane = new JTextPane();
        pane.setText(FONT_PREVIEW_TEXT);
        pane.setEditable(false);
        return pane;
    }

    private Color getDefaultBackground() {
        return com.intellij.util.ui.UIUtil.getPanelBackground();
    }

    @NotNull
    private JBPanel<?> createRootPanel() {
        JBPanel<?> panel = new JBPanel<>(new BorderLayout());
        panel.setBorder(JBUI.Borders.empty(10));

        JBPanel<?> contentPanel = new JBPanel<>();
        contentPanel.setLayout(new BoxLayout(contentPanel, BoxLayout.Y_AXIS));

        contentPanel.add(createReadingPanel());
        contentPanel.add(Box.createVerticalStrut(JBUI.scale(10)));
        contentPanel.add(createAppearancePanel());
        contentPanel.add(Box.createVerticalStrut(JBUI.scale(10)));
        contentPanel.add(createRulePanel());
        contentPanel.add(Box.createVerticalStrut(JBUI.scale(10)));
        contentPanel.add(createShortcutGroupPanel());
        contentPanel.add(Box.createVerticalStrut(JBUI.scale(10)));
        contentPanel.add(customParamTablePanel);
        contentPanel.add(Box.createVerticalGlue());

        panel.add(new JBScrollPane(contentPanel), BorderLayout.CENTER);

        return panel;
    }

    /**
     * 阅读分组：阅读模式开关与阅读时长统计
     */
    @NotNull
    private JPanel createReadingPanel() {
        statsLabel = new JBLabel();

        JButton refreshStatsButton = new JButton("刷新");
        refreshStatsButton.addActionListener(e -> refreshStats());

        JButton resetStatsButton = new JButton("重置");
        resetStatsButton.setToolTipText("清空已累计的阅读时长统计");
        resetStatsButton.addActionListener(e -> {
            ReadingStatsStorage.getInstance().reset();
            refreshStats();
        });

        JPanel panel = FormBuilder.createFormBuilder()
                .addComponent(enableInLineModelCheckBox, JBUI.scale(5))
                .addLabeledComponent(new JBLabel("行内每行字数:"),
                        row(inlineCharsPerLineSpinner, grayHint("(默认 30)")), false)
                .addComponent(enableWindowSyncCheckBox, JBUI.scale(5))
                .addLabeledComponent(new JBLabel("进度定位校准:"),
                        row(progressSyncOffsetSpinner, grayHint("字符(正值靠上 / 负值靠下)")), false)
                .addLabeledComponent(new JBLabel("阅读时长:"),
                        row(statsLabel, refreshStatsButton, resetStatsButton), false)
                .getPanel();

        panel.setBorder(IdeBorderFactory.createTitledBorder("阅读"));

        return panel;
    }

    private void refreshStats() {
        ReadingStatsStorage stats = ReadingStatsStorage.getInstance();
        statsLabel.setText("今日 %s · 本周 %s · 累计 %s".formatted(
                formatDuration(stats.getTodaySeconds()),
                formatDuration(stats.getWeekSeconds()),
                formatDuration(stats.getTotalSeconds())));
    }

    private String formatDuration(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;

        return hours > 0
                ? "%d 小时 %d 分".formatted(hours, minutes)
                : "%d 分".formatted(minutes);
    }

    /**
     * 外观分组：字体、颜色、排版参数与实时预览
     */
    @NotNull
    private JPanel createAppearancePanel() {
        JPanel backgroundRow = row(customBackgroundCheckBox, backgroundColorButton);
        JPanel fontSizeRow = row(fontSizeSpinner, grayHint("(0=使用编辑器默认)"));

        JPanel formPanel = FormBuilder.createFormBuilder()
                .setVerticalGap(JBUI.scale(5))
                .addLabeledComponent(new JBLabel("正文字体颜色:"), row(fontColorButton), false)
                .addLabeledComponent(new JBLabel("正文背景:"), backgroundRow, false)
                .addLabeledComponent(new JBLabel("正文字体:"), fontNameComboBox, false)
                .addLabeledComponent(new JBLabel("正文字体大小:"), fontSizeRow, false)
                .addLabeledComponent(new JBLabel("正文字体行高:"), lineHeightSpinner, false)
                .addLabeledComponent(new JBLabel("段落间距:"), row(paragraphSpacingSpinner, grayHint("像素")), false)
                .addLabeledComponent(new JBLabel("首行缩进:"), row(firstLineIndentSpinner, grayHint("像素")), false)
                .addLabeledComponent(new JBLabel("对齐方式:"), alignmentComboBox, false)
                .addComponent(hideChapterTitleCheckBox, JBUI.scale(5))
                .addComponent(enableBodyImageCheckBox, JBUI.scale(5))
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();

        JBScrollPane previewScrollPane = new JBScrollPane(fontPreviewPane);
        previewScrollPane.setPreferredSize(JBUI.size(320, 170));
        previewScrollPane.setBorder(IdeBorderFactory.createTitledBorder("效果预览"));

        JBPanel<?> contentPanel = new JBPanel<>(new BorderLayout(JBUI.scale(10), 0));
        contentPanel.add(formPanel, BorderLayout.WEST);
        contentPanel.add(previewScrollPane, BorderLayout.CENTER);

        contentPanel.setBorder(IdeBorderFactory.createTitledBorder("外观"));

        return contentPanel;
    }

    /**
     * 高级分组：日志开关与恢复默认
     */
    @NotNull
    private JPanel createAdvancedPanel() {
        JPanel actionsRow = row(createResetButton());

        JPanel panel = FormBuilder.createFormBuilder()
                .addComponent(enableErrorLogCheckBox, JBUI.scale(5))
                .addLabeledComponent(new JBLabel("其他操作:"), actionsRow, false)
                .getPanel();

        panel.setBorder(IdeBorderFactory.createTitledBorder("高级"));

        return panel;
    }

    @NotNull
    private JButton createResetButton() {
        JButton button = new JButton("恢复默认");
        button.setToolTipText("恢复外观与阅读默认值，自定义 API 参数不受影响");
        button.addActionListener(e -> {
            viewModel.resetToDefaults();
            refresh();
        });
        return button;
    }

    private JPanel row(Component... components) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0));
        for (Component component : components) {
            panel.add(component);
        }
        return panel;
    }

    private JBLabel grayHint(String text) {
        JBLabel label = new JBLabel(text);
        label.setForeground(JBColor.GRAY);
        return label;
    }

    /**
     * 缩短过长的预览文本，避免超出一行
     */
    private static String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 120 ? text.substring(0, 120) + "..." : text;
    }

    private void bindToViewModel() {
        enableErrorLogCheckBox.addActionListener(e ->
                viewModel.setEnableErrorLog(enableErrorLogCheckBox.isSelected())
        );

        enableInLineModelCheckBox.addActionListener(e ->
                viewModel.setEnableInLineMode(enableInLineModelCheckBox.isSelected())
        );

        inlineCharsPerLineSpinner.addChangeListener(e ->
                viewModel.setInlineCharsPerLine((int) inlineCharsPerLineSpinner.getValue())
        );

        progressSyncOffsetSpinner.addChangeListener(e ->
                viewModel.setProgressSyncOffset((int) progressSyncOffsetSpinner.getValue())
        );

        hideChapterTitleCheckBox.addActionListener(e -> {
            viewModel.setHideChapterTitle(hideChapterTitleCheckBox.isSelected());
            updateFontPreview();
        });

        enableBodyImageCheckBox.addActionListener(e ->
                viewModel.setEnableBodyImage(enableBodyImageCheckBox.isSelected())
        );

        enableReplaceRuleCheckBox.addActionListener(e ->
                viewModel.setEnableReplaceRule(enableReplaceRuleCheckBox.isSelected())
        );

        enableWindowSyncCheckBox.addActionListener(e ->
                viewModel.setEnableWindowSync(enableWindowSyncCheckBox.isSelected())
        );

        fontColorButton.addActionListener(e -> syncFontColor());

        customBackgroundCheckBox.addActionListener(e -> {
            updateBackgroundEnabled();
            syncBackgroundColor();
            updateFontPreview();
        });

        backgroundColorButton.addActionListener(e -> {
            syncBackgroundColor();
            updateFontPreview();
        });

        fontNameComboBox.addActionListener(e -> {
            viewModel.setFontName((String) fontNameComboBox.getSelectedItem());
            updateFontPreview();
        });

        fontSizeSpinner.addChangeListener(e -> {
            viewModel.setFontSize((int) fontSizeSpinner.getValue());
            updateFontPreview();
        });

        lineHeightSpinner.addChangeListener(e -> {
            viewModel.setLineHeight((double) lineHeightSpinner.getValue());
            updateFontPreview();
        });

        paragraphSpacingSpinner.addChangeListener(e -> {
            viewModel.setParagraphSpacing((int) paragraphSpacingSpinner.getValue());
            updateFontPreview();
        });

        firstLineIndentSpinner.addChangeListener(e -> {
            viewModel.setFirstLineIndent((int) firstLineIndentSpinner.getValue());
            updateFontPreview();
        });

        alignmentComboBox.addActionListener(e -> {
            viewModel.setAlignment((String) alignmentComboBox.getSelectedItem());
            updateFontPreview();
        });

        customParamTablePanel.addChangeListener(viewModel::setCustomParams);
    }

    /**
     * 同步背景色选择：未勾选自定义时写入 null，表示跟随主题
     */
    private void syncBackgroundColor() {
        viewModel.setBackgroundColor(customBackgroundCheckBox.isSelected()
                ? backgroundColorButton.getSelectedColor()
                : null);
    }

    private void updateBackgroundEnabled() {
        backgroundColorButton.setEnabled(customBackgroundCheckBox.isSelected());
    }

    /**
     * 同步字体颜色
     */
    private void syncFontColor() {
        Color newColor = fontColorButton.getSelectedColor();
        if (newColor == null) {
            return;
        }

        updateFontPreview(null, newColor, null);
        viewModel.setFontColor(newColor);
    }

    private void updateFontPreview() {
        try {
            String fontName = (String) fontNameComboBox.getSelectedItem();
            if (fontName == null) {
                return;
            }

            int fontSize = (int) fontSizeSpinner.getValue();
            if (fontSize <= 0) {
                fontSize = fontSizeSpinner.getFont().getSize();
            }

            double lineHeight = (double) lineHeightSpinner.getValue();

            // 颜色控件在设置页首次构建时可能尚未赋值，此处允许为空
            Color fontColor = fontColorButton.getSelectedColor();

            updateFontPreview(new Font(fontName, Font.PLAIN, fontSize),
                    fontColor == null ? null : new JBColor(fontColor, fontColor),
                    lineHeight);
        } catch (Exception e) {
            // 使用 warn 级：error 级会被平台当作插件缺陷上报给 JetBrains
            log.warn("更新字体预览时出错", e);
        }
    }

    private void updateFontPreview(Font font, Color textBodyFontColor, Double lineHeight) {
        ApplicationManager.getApplication().invokeLater(() -> {
            Optional.ofNullable(font).ifPresent(fontPreviewPane::setFont);
            Optional.ofNullable(textBodyFontColor).ifPresent(fontPreviewPane::setForeground);

            fontPreviewPane.setBackground(viewModel.getBackgroundColor() != null
                    ? viewModel.getBackgroundColor()
                    : getDefaultBackground());

            double effectiveLineHeight = lineHeight != null ? lineHeight : viewModel.getLineHeight();
            applyPreviewParagraphAttributes(effectiveLineHeight);
        });
    }

    /**
     * 预览区与正文使用同一套段落属性，保证「所见即所得」
     */
    private void applyPreviewParagraphAttributes(double lineHeight) {
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        StyleConstants.setLineSpacing(attributes, (float) (lineHeight - 1.0));
        StyleConstants.setSpaceBelow(attributes, Math.max(0, viewModel.getParagraphSpacing()));
        StyleConstants.setFirstLineIndent(attributes, Math.max(0, viewModel.getFirstLineIndent()));
        StyleConstants.setAlignment(attributes, toSwingAlignment(viewModel.getAlignment()));

        StyledDocument document = fontPreviewPane.getStyledDocument();
        document.setParagraphAttributes(0, document.getLength(), attributes, false);
    }

    private int toSwingAlignment(String name) {
        return switch (PluginSettingsStorage.TextAlignment.parse(name)) {
            case LEFT -> StyleConstants.ALIGN_LEFT;
            case CENTER -> StyleConstants.ALIGN_CENTER;
            case RIGHT -> StyleConstants.ALIGN_RIGHT;
            case JUSTIFIED -> StyleConstants.ALIGN_JUSTIFIED;
        };
    }

    // ==================== 验证结果处理 ====================

    private void onValidationResult(ValidationResult result) {
        customParamTablePanel.showValidationErrors(result);
    }
}
