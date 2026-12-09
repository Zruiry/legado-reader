package com.nancheung.plugins.jetbrains.legadoreader.presentation.common;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.util.messages.MessageBusConnection;
import com.nancheung.plugins.jetbrains.legadoreader.event.*;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * UI 事件订阅器基类
 * 提供事件分发和 EDT 线程保证
 * 所有 UI 组件都应该继承此类并订阅事件
 * 必须在子类构造函数中调用 super() 来激活订阅
 * 需要消费什么事件就重写对应的方法
 * <p>
 * 生命周期：订阅持有 MessageBusConnection，必须把实例注册到对应父 Disposable
 * （窗口级组件注册到 Content，Application 级组件不注册），否则订阅不会释放
 *
 * @author NanCheung
 */
@Slf4j
public abstract class UIEventSubscriber implements ReaderEventListener, Disposable {

    /**
     * 当前存活的订阅者数量，用于排查订阅泄漏
     */
    private static final AtomicInteger ACTIVE_SUBSCRIBERS = new AtomicInteger();

    private final MessageBusConnection connection;

    private volatile boolean disposed;

    /**
     * 构造函数中自动订阅事件
     * 子类需要调用 super() 来激活订阅
     */
    protected UIEventSubscriber() {
        this.connection = ApplicationManager.getApplication()
                .getMessageBus()
                .connect();
        this.connection.subscribe(ReaderEventListener.TOPIC, this);

        log.debug("UI 订阅器已注册: {}，当前存活订阅数={}",
                this.getClass().getSimpleName(), ACTIVE_SUBSCRIBERS.incrementAndGet());
    }

    /**
     * 释放订阅
     * 由父 Disposable 触发；Application 级订阅者不注册父级，故不会自动释放
     */
    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        connection.disconnect();

        log.debug("UI 订阅器已释放: {}，当前存活订阅数={}",
                this.getClass().getSimpleName(), ACTIVE_SUBSCRIBERS.decrementAndGet());
    }

    /**
     * 订阅是否已释放
     * 平台 242 的 Disposable 只有 dispose()，此处自行维护释放状态
     */
    public boolean isDisposed() {
        return disposed;
    }

    /**
     * 处理事件（final，不可重写）
     * 确保所有事件处理都在 EDT 线程中执行
     *
     * @param event 事件对象
     */
    @Override
    public final void onEvent(ReaderEvent event) {
        // 已释放的订阅者可能仍有排队中的事件，直接丢弃
        if (disposed) {
            return;
        }

        // 确保在 EDT 线程中执行 UI 更新
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed) {
                return;
            }

            try {
                dispatchEvent(event);
            } catch (Exception e) {
                // 使用 warn 级：error 级会被平台当作插件缺陷上报给 JetBrains
                log.warn("UI 事件处理失败: {}", event.getClass().getSimpleName(), e);
            }
        });
    }

    /**
     * 分发事件到具体处理方法
     *
     * @param event 事件对象
     */
    private void dispatchEvent(ReaderEvent event) {
        switch (event) {
            case BookshelfEvent e -> onBookshelfEvent(e);
            case ReadingEvent e -> onReadingEvent(e);
            case PaginationEvent e -> onPaginationEvent(e);
            case SettingsChangedEvent e -> onSettingsChangedEvent(e);
        }
    }

    /**
     * 处理书架事件
     * 用于显示书架列表、加载状态等
     *
     * @param event 书架事件
     */
    protected void onBookshelfEvent(BookshelfEvent event) {
        // 子类可选择性重写
    }

    /**
     * 处理阅读内容事件
     * 用于显示章节内容、加载状态、错误提示等
     *
     * @param event 阅读事件
     */
    protected void onReadingEvent(ReadingEvent event) {
        // 子类可选择性重写
    }

    /**
     * 处理分页事件
     * 用于更新当前页显示
     *
     * @param event 分页事件
     */
    protected void onPaginationEvent(PaginationEvent event) {
        // 子类可选择性重写
    }

    /**
     * 处理设置变更事件
     * 用于响应用户在设置页面的修改
     *
     * @param event 设置变更事件
     */
    protected void onSettingsChangedEvent(SettingsChangedEvent event) {
        // 子类可选择性重写
    }
}
