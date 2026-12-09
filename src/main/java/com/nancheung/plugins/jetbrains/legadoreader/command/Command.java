package com.nancheung.plugins.jetbrains.legadoreader.command;

import com.intellij.openapi.project.Project;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.CommandPayload;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 用户指令（不可变）
 * 封装用户发起的操作及其参数
 *
 * @param id        指令唯一 ID（用于追踪和关联事件）
 * @param type      指令类型
 * @param payload   指令参数（可能为 null）
 * @param project   发起指令的 IDE 窗口（可能为 null，例如无窗口上下文）
 * @param timestamp 指令发起时间戳
 * @author NanCheung
 */
public record Command(
        String id,
        CommandType type,
        @Nullable CommandPayload payload,
        @Nullable Project project,
        long timestamp
) {
    /**
     * 创建无参数指令（自动生成 ID 和时间戳）
     */
    public static Command of(CommandType type) {
        return of(null, type, null);
    }

    /**
     * 创建带参数指令（自动生成 ID 和时间戳）
     */
    public static Command of(CommandType type, CommandPayload payload) {
        return of(null, type, payload);
    }

    /**
     * 创建无参数指令，并绑定发起窗口
     * 分页类指令必须绑定 project，否则无法定位到该窗口自己的分页器
     */
    public static Command of(@Nullable Project project, CommandType type) {
        return of(project, type, null);
    }

    /**
     * 创建带参数指令，并绑定发起窗口
     */
    public static Command of(@Nullable Project project, CommandType type, @Nullable CommandPayload payload) {
        return new Command(
                UUID.randomUUID().toString(),
                type,
                payload,
                project,
                System.currentTimeMillis()
        );
    }
}
