package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiException;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.service.ApiCapabilityService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ChapterCacheService;
import com.nancheung.plugins.jetbrains.legadoreader.storage.AddressHistoryStorage;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.event.ItemEvent;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 地址栏面板组件（通用）
 * 负责管理地址输入框、历史记录下拉框、刷新按钮和异步加载逻辑
 *
 * @param <T> 加载结果的数据类型
 * @author NanCheung
 */
@Slf4j
public class AddressBarPanel<T> extends JBPanel<AddressBarPanel<T>> {

    /**
     * 默认地址：无协议前缀，由地址规范化逻辑补全
     */
    private static final String DEFAULT_ADDRESS = "127.0.0.1:1122";

    // ==================== UI 组件 ====================
    private JBTextField addressTextField;
    private ComboBox<String> addressHistoryBox;

    /**
     * 加载中标志：避免重复触发同一批请求
     */
    private final AtomicBoolean loading = new AtomicBoolean();

    // ==================== 数据模型 ====================
    private final DefaultComboBoxModel<String> addressHistoryModel = new DefaultComboBoxModel<>();

    // ==================== 回调接口 ====================
    private final Supplier<T> loadAction;
    private final Consumer<T> onLoadSucceeded;
    private final Consumer<String> onLoadFailed;

    // ==================== 构造函数 ====================

    /**
     * 创建地址栏面板
     *
     * @param loadAction      加载动作（在后台线程执行）
     * @param onLoadSucceeded 加载成功回调（在 EDT 线程执行）
     * @param onLoadFailed    加载失败回调（在 EDT 线程执行，参数为可读的失败原因）
     */
    public AddressBarPanel(Supplier<T> loadAction, Consumer<T> onLoadSucceeded, Consumer<String> onLoadFailed) {
        this.loadAction = loadAction;
        this.onLoadSucceeded = onLoadSucceeded;
        this.onLoadFailed = onLoadFailed;
        initializeUI();
        bindEventListeners();
    }

    // ==================== UI 创建方法 ====================

    private void initializeUI() {
        // 输入框占满剩余宽度，历史下拉框按内容自适应，窗口变窄时仍可用
        setLayout(new BorderLayout(JBUI.scale(4), 0));
        setBorder(JBUI.Borders.empty(4));

        addressTextField = new JBTextField();
        addressTextField.setName("addressTextField");

        addressHistoryBox = new ComboBox<>(addressHistoryModel);
        addressHistoryBox.setName("addressHistoryBox");
        addressHistoryBox.setPrototypeDisplayValue("000.000.000.000:00000");

        add(addressTextField, BorderLayout.CENTER);
        add(addressHistoryBox, BorderLayout.EAST);
    }

    private void bindEventListeners() {
        // 回车即加载，避免必须点按钮
        addressTextField.addActionListener(e -> load());

        addressHistoryBox.addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.SELECTED && e.getItem() != null) {
                addressTextField.setText(e.getItem().toString());
            }
        });
    }

    /**
     * 执行加载
     * 在后台线程执行加载动作，在 EDT 线程执行回调；加载期间禁用输入避免重复触发
     */
    public void load() {
        if (!loading.compareAndSet(false, true)) {
            log.debug("已有加载任务在执行，忽略重复请求");
            return;
        }

        String text = addressTextField.getText();
        AddressHistoryStorage.getInstance().addAddress(text);

        // 换了服务端，之前的能力判定与协议结论都不再适用
        ApiCapabilityService.getInstance().reset();
        ApiUtil.resetProtocolCache();
        ChapterCacheService.getInstance().clear();

        refreshHistory();
        setInputEnabled(false);

        CompletableFuture.supplyAsync(loadAction, AppExecutorUtil.getAppExecutorService())
                .handle((result, throwable) -> {
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (throwable == null) {
                            onLoadSucceeded.accept(result);
                            return;
                        }

                        Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                        if (Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableErrorLog)) {
                            // 使用 warn 级：error 级会被平台当作插件缺陷上报给 JetBrains
                            log.warn("加载失败", cause);
                        }
                        onLoadFailed.accept(buildErrorMessage(cause));
                    });
                    return null;
                })
                .whenComplete((aVoid, throwable) -> ApplicationManager.getApplication().invokeLater(() -> {
                    loading.set(false);
                    setInputEnabled(true);
                }));
    }

    private void setInputEnabled(boolean enabled) {
        addressTextField.setEnabled(enabled);
        addressHistoryBox.setEnabled(enabled && addressHistoryModel.getSize() > 0);
    }

    /**
     * 刷新历史记录
     * 从 AddressHistoryStorage 加载历史并更新 UI
     */
    public void refreshHistory() {
        List<String> history = AddressHistoryStorage.getInstance().getAddressList();
        addressHistoryModel.removeAllElements();
        addressHistoryModel.addAll(history);

        if (history.isEmpty()) {
            addressHistoryBox.setEnabled(false);
            addressTextField.setText(DEFAULT_ADDRESS);
            addressHistoryModel.addElement(DEFAULT_ADDRESS);
            return;
        }

        addressHistoryBox.setEnabled(true);
        addressHistoryModel.setSelectedItem(history.getFirst());
        addressTextField.setText(history.getFirst());
    }

    /**
     * 从异常链中提取可读的失败原因
     */
    private static String buildErrorMessage(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ApiException apiException) {
                return apiException.getUserMessage();
            }
        }

        String message = error != null ? error.getMessage() : null;
        return message != null && !message.isBlank() ? message : "请求失败，请检查地址与网络后重试。";
    }
}
