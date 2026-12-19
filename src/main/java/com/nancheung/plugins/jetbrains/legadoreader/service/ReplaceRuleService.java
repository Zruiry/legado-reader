package com.nancheung.plugins.jetbrains.legadoreader.service;

import cn.hutool.core.lang.TypeReference;
import cn.hutool.json.JSONUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.ReplaceRuleDTO;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 替换规则服务（Application Service）
 * <p>
 * 规则在本地对正文做净化，与阅读 APP 的处理保持一致：
 * 仅在设置开启时生效，非法正则会被跳过而不是让整章内容渲染失败
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class ReplaceRuleService {

    /**
     * 已编译的可用规则
     */
    private volatile List<CompiledRule> compiledRules = List.of();

    /**
     * 当前生效的规则原文，用于服务端对照（编译后丢失 isRegex 等信息）
     */
    private volatile List<ReplaceRuleDTO> activeRules = List.of();

    /**
     * 编译后的规则
     *
     * @param name        规则名（用于日志）
     * @param pattern     已编译表达式
     * @param replacement 替换内容
     */
    private record CompiledRule(String name, Pattern pattern, String replacement) {
    }

    public static ReplaceRuleService getInstance() {
        return ApplicationManager.getApplication().getService(ReplaceRuleService.class);
    }

    /**
     * 从服务端拉取规则并编译
     *
     * @return 编译成功的规则数量
     */
    public int refresh() {
        List<ReplaceRuleDTO> rules = sortByOrder(fetchRules());
        List<CompiledRule> compiled = new ArrayList<>();
        List<ReplaceRuleDTO> usable = new ArrayList<>();

        for (ReplaceRuleDTO rule : rules) {
            CompiledRule compiledRule = compile(rule);
            if (compiledRule != null) {
                compiled.add(compiledRule);
                usable.add(rule);
            }
        }

        this.compiledRules = List.copyOf(compiled);
        this.activeRules = List.copyOf(usable);
        log.info("替换规则加载完成，可用规则 {} 条", compiled.size());

        return compiled.size();
    }

    /**
     * 当前生效的规则原文
     */
    @NotNull
    public List<ReplaceRuleDTO> getActiveRules() {
        return activeRules;
    }

    /**
     * 按规则净化正文
     * 设置未开启或无可用规则时原样返回
     */
    @NotNull
    public String apply(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }

        if (!isEnabled()) {
            return text;
        }

        return applyRules(text);
    }

    /**
     * 按规则净化正文，不受「启用替换规则」开关影响
     * <p>
     * 用于生成与阅读 APP 对齐的进度定位文本：阅读 APP 侧始终应用自己的替换规则
     */
    @NotNull
    public String applyRegardlessOfSwitch(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        return applyRules(text);
    }

    private String applyRules(String text) {
        String result = text;
        for (CompiledRule rule : compiledRules) {
            try {
                result = rule.pattern().matcher(result).replaceAll(rule.replacement());
            } catch (Exception e) {
                log.debug("替换规则执行失败，跳过: {}", rule.name(), e);
            }
        }
        return result;
    }

    /**
     * 服务端执行单条规则（设置页对照用）
     * <p>
     * 用于确认本地净化结果与服务端一致；单条规则才可对照，规则集无法逐条提交
     */
    @Nullable
    public String testRule(@NotNull ReplaceRuleDTO rule, @NotNull String text) {
        return ApiUtil.testReplaceRule(rule, text);
    }

    /**
     * 当前生效的规则数量
     */
    public int getRuleCount() {
        return compiledRules.size();
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableReplaceRule);
    }

    private List<ReplaceRuleDTO> fetchRules() {
        String raw = ApiUtil.getReplaceRules();
        if (raw == null || raw.isBlank()) {
            return List.of();
        }

        try {
            List<ReplaceRuleDTO> rules = JSONUtil.toBean(raw, new TypeReference<List<ReplaceRuleDTO>>() {
            }, true);
            return rules == null ? List.of() : rules;
        } catch (Exception e) {
            log.warn("替换规则解析失败", e);
            return List.of();
        }
    }

    private CompiledRule compile(ReplaceRuleDTO rule) {
        if (rule == null || Boolean.FALSE.equals(rule.getIsEnabled())) {
            return null;
        }

        String pattern = rule.getPattern();
        if (pattern == null || pattern.isEmpty()) {
            return null;
        }

        String replacement = rule.getReplacement() != null ? rule.getReplacement() : "";

        try {
            // 非正则规则按字面量匹配，避免用户内容中的元字符被当作语法
            Pattern compiled = Boolean.TRUE.equals(rule.getIsRegex())
                    ? Pattern.compile(pattern, Pattern.DOTALL)
                    : Pattern.compile(Pattern.quote(pattern), Pattern.DOTALL);
            return new CompiledRule(rule.getName(), compiled, replacement);
        } catch (PatternSyntaxException e) {
            log.warn("替换规则正则非法，已跳过: {}", rule.getName(), e);
            return null;
        }
    }

    /**
     * 按 order 排序，越小越先执行
     */
    private List<ReplaceRuleDTO> sortByOrder(List<ReplaceRuleDTO> rules) {
        List<ReplaceRuleDTO> sorted = new ArrayList<>(rules);
        sorted.sort(Comparator.comparingInt(rule -> rule.getOrder() == null ? Integer.MAX_VALUE : rule.getOrder()));
        return sorted;
    }
}
