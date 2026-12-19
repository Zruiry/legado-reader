package com.nancheung.plugins.jetbrains.legadoreader.command.handler;

import com.intellij.openapi.project.Project;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.CommandPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.EventPublisher;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReadingEvent;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReadingProgressSyncService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReadingSessionStateMachine;
import com.nancheung.plugins.jetbrains.legadoreader.service.TrialReadService;
import lombok.extern.slf4j.Slf4j;

/**
 * 返回书架指令处理器
 * 结束当前阅读会话，清空阅读状态
 *
 * @author NanCheung
 */
@Slf4j
public class BackToBookshelfHandler implements CommandHandler<CommandPayload> {

    @Override
    public CommandType supportedType() {
        return CommandType.BACK_TO_BOOKSHELF;
    }

    @Override
    public void handle(Command command) {
        ReadingSessionManager sessionManager = ReadingSessionManager.getInstance();
        ReadingSessionStateMachine stateMachine = ReadingSessionStateMachine.getInstance();
        EventPublisher publisher = EventPublisher.getInstance();

        log.info("返回书架，结束阅读会话");

        // 1. 发布会话结束事件（全窗口响应，各窗口自行切回书架）
        publisher.publish(ReadingEvent.sessionEnded(command.project(), command.id()));

        // 2. 清空阅读会话，并丢弃尚未执行的进度同步任务
        ReadingProgressSyncService.getInstance().cancelPending();
        sessionManager.clear();

        // 3. 清空发起窗口的分页数据
        Project project = command.project();
        if (project != null && !project.isDisposed()) {
            PaginationManager.getInstance(project).clearAll();
        }

        // 4. 状态转换到空闲
        stateMachine.reset();

        // 5. 结束试读：把为试读写入服务端的书籍移除，书架不留痕迹
        TrialReadService.getInstance().discardTrialBook();

        log.debug("阅读会话已清空");
    }
}
