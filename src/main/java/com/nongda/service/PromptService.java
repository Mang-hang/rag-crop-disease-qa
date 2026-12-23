package com.nongda.service;

import com.nongda.entity.ModulePrompt;
import com.nongda.mapper.ModulePromptMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 场景提示词服务：启动时把 module_prompt 表整表加载进内存 Map，
 * 聊天时直接查 Map，不为每次问答多打一次数据库。
 *
 * 数据库里没有该 key（或整表为空）时，回落到内置文案 —— 服务永远有提示词可用。
 */
@Service
public class PromptService {

    private static final Logger log = LoggerFactory.getLogger(PromptService.class);

    /** 内置兜底：表还没初始化/被清空时用 */
    private static final String FALLBACK_PROMPT =
            "你是「农作物病虫害诊断系统」的农业专家助手「农博士」。回答一律使用中文 Markdown 格式，分点说明、通俗易懂。"
                    + "最后提醒一句：AI 建议仅供参考，重大病虫害或用药请咨询当地农技站或农艺师。";

    private final ModulePromptMapper modulePromptMapper;

    /** module_key -> system_prompt */
    private final Map<String, String> promptCache = new ConcurrentHashMap<>();

    public PromptService(ModulePromptMapper modulePromptMapper) {
        this.modulePromptMapper = modulePromptMapper;
    }

    @PostConstruct
    public void load() {
        promptCache.clear();
        modulePromptMapper.selectList(null)
                .forEach(p -> promptCache.put(p.getModuleKey(), p.getSystemPrompt()));
        log.info("已加载 {} 套场景提示词: {}", promptCache.size(), promptCache.keySet());
    }

    /**
     * 按场景取提示词，取不到用 free 场景的提示词，再取不到用内置兜底。
     */
    public String getByKey(String moduleKey) {
        if (moduleKey != null) {
            String hit = promptCache.get(moduleKey);
            if (hit != null && !hit.isBlank()) {
                return hit;
            }
        }
        return promptCache.getOrDefault("free", FALLBACK_PROMPT);
    }

    /** 数据库里改了提示词后，调这个方法热刷新（不用重启） */
    public void reload() {
        load();
    }
}
