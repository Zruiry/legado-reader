package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 阅读服务能力服务（Application Service）
 * <p>
 * 不同部署形态（手机版 / 服务器版、不同版本）对接口的支持度差异很大，
 * 这里不主动探测写操作（会产生副作用），而是记录调用过程中暴露的「接口不存在」，
 * 供 UI 隐藏入口，避免用户反复点击必然失败的功能
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class ApiCapabilityService {

    /**
     * 可降级的功能点
     */
    public enum Feature {
        /**
         * 封面图片
         */
        COVER("封面"),

        /**
         * 正文插图
         */
        IMAGE("正文插图"),

        /**
         * 书架写操作（加入 / 移除）
         */
        WRITE("书架写操作"),

        /**
         * 替换规则
         */
        REPLACE_RULE("替换规则"),

        /**
         * 在线搜书
         */
        SEARCH("在线搜书");

        private final String displayName;

        Feature(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    /**
     * 已确认不可用的功能
     */
    private final Set<Feature> unavailable = ConcurrentHashMap.newKeySet();

    public static ApiCapabilityService getInstance() {
        return ApplicationManager.getApplication().getService(ApiCapabilityService.class);
    }

    /**
     * 功能是否可用（默认可用，直到出现明确的「接口不存在」证据）
     */
    public boolean isAvailable(@NotNull Feature feature) {
        return !unavailable.contains(feature);
    }

    /**
     * 记录一次调用失败
     * 仅当失败原因是接口不存在时才降级，网络抖动等临时故障不改变能力判定
     */
    public void reportFailure(@NotNull Feature feature, @NotNull Throwable error) {
        if (!isUnsupported(error)) {
            return;
        }

        if (unavailable.add(feature)) {
            log.info("阅读服务不支持 {}，已隐藏相关入口", feature.getDisplayName());
        }
    }

    /**
     * 调用成功后恢复可用（服务端升级后无需重启 IDE）
     */
    public void reportSuccess(@NotNull Feature feature) {
        unavailable.remove(feature);
    }

    /**
     * 地址变更时重置，避免上一个服务端的结论影响新服务端
     */
    public void reset() {
        unavailable.clear();
    }

    private boolean isUnsupported(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ApiException apiException
                    && apiException.getReason() == ApiException.Reason.UNSUPPORTED) {
                return true;
            }
        }
        return false;
    }
}
