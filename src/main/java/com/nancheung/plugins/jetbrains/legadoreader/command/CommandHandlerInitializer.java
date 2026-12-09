package com.nancheung.plugins.jetbrains.legadoreader.command;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.StartupActivity;
import com.nancheung.plugins.jetbrains.legadoreader.command.handler.*;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.editorline.EditorLineReaderService;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 指令处理器初始化器
 * <p>
 * 注册结果保存在 Application 级单例中，与 project 生命周期无关；
 * 这里只负责「尽早触发一次」，幂等保护由 {@link #initialized} 与
 * {@link CommandBus} 的懒加载共同保证，因此关闭首个 project 后再开窗口依然可用
 *
 * @author NanCheung
 */
@Slf4j
public class CommandHandlerInitializer implements StartupActivity {

    private static final AtomicBoolean initialized = new AtomicBoolean(false);

    @Override
    public void runActivity(@NotNull Project project) {
        initializeHandlers();
    }

    /**
     * 初始化并注册所有处理器
     * 幂等：重复调用只生效一次，允许多个触发点（启动活动、首次指令分发）
     */
    public static void initializeHandlers() {
        if (!initialized.compareAndSet(false, true)) {
            log.debug("处理器已初始化，跳过");
            return;
        }

        log.info("开始注册指令处理器...");

        // 行内阅读服务为 Application 级订阅者，这里主动取一次实例以确保启动即订阅
        EditorLineReaderService.getInstance();

        CommandHandlerRegistry registry = CommandHandlerRegistry.getInstance();

        // ========== 章节切换处理器 ==========
        registry.register(new NextChapterHandler());
        registry.register(new PreviousChapterHandler());

        // ========== 翻页处理器 ==========
        registry.register(new NextPageHandler());
        registry.register(new PreviousPageHandler());

        // ========== 章节跳转处理器 ==========
        registry.register(new JumpToChapterHandler());

        // ========== 书籍选择处理器 ==========
        registry.register(new SelectBookHandler());

        // ========== 会话管理处理器 ==========
        registry.register(new BackToBookshelfHandler());
        registry.register(new ToggleReadingModeHandler());

        log.info("指令处理器注册完成，共 {} 个处理器", registry.size());
    }
}
