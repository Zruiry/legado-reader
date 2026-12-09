package com.nancheung.plugins.jetbrains.legadoreader.command.handler;

import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.CommandPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.EventPublisher;
import com.nancheung.plugins.jetbrains.legadoreader.event.SettingsChangedEvent;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;

/**
 * 切换阅读模式指令处理器
 * 切换行内阅读模式的显示/隐藏状态，并通知订阅者重建分页结果
 *
 * @author NanCheung
 */
@Slf4j
public class ToggleReadingModeHandler implements CommandHandler<CommandPayload> {

    @Override
    public CommandType supportedType() {
        return CommandType.TOGGLE_READING_MODE;
    }

    @Override
    public void handle(Command command) {
        PluginSettingsStorage settingsStorage = PluginSettingsStorage.getInstance();

        boolean newState = settingsStorage.toggleReadingMode();

        log.info("切换阅读模式: {}", newState ? "已开启行内阅读模式" : "已关闭行内阅读模式");

        // 通知订阅者：行内模式开关变化需要按当前会话内容建立或清理分页结果
        EventPublisher.getInstance().publish(SettingsChangedEvent.displaySettings(newState));
    }
}
