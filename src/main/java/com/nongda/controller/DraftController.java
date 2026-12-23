package com.nongda.controller;

import com.nongda.common.BizException;
import com.nongda.common.Result;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 作业三：草稿生成接口
 * POST /api/v1/drafts/generate
 * 输入：{ "prompt": "用户对草稿的需求描述", "type": "通用/农业/教学..." }
 * 输出：{ code: 200, data: { content, model, costMs } }
 *
 * 不登录也能调，拦截器里已放行 /api/v1/drafts/**。
 * 这是一条"无状态"接口——不进会话记忆、不写问答台账，纯 prompt → AI → 返回。
 */
@RestController
@RequestMapping("/api/v1/drafts")
public class DraftController {

    private final ChatClient chatClient;

    public DraftController(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    /**
     * 根据用户需求调用大模型生成一份结构化草稿。
     *
     * @param body  { prompt: 必填，type: 可选 }
     */
    @PostMapping("/generate")
    public Result<?> generate(@RequestBody Map<String, String> body) {
        String prompt = body.get("prompt");
        String type = body.getOrDefault("type", "通用");

        if (prompt == null || prompt.isBlank()) {
            throw new BizException("prompt 不能为空");
        }
        if (prompt.length() > 2000) {
            throw new BizException("prompt 过长，最多 2000 字");
        }

        // 一个简短的系统提示：让模型按"草稿"的结构输出，而不是随口扯一段
        String system = """
                你是一名专业的草稿生成助手。根据用户的需求，输出一份结构清晰的草稿。
                要求：
                1. 用中文 Markdown 格式；
                2. 至少包含 3 个小节，用 ## 标题；
                3. 每个小节下给要点用 - 列出；
                4. 末尾加一个"下一步建议"段落；
                5. 不要出现"你好""好的""这是一份草稿"这类客套话，直接输出草稿内容。
                类型标签：%s
                """.formatted(type);

        long t0 = System.currentTimeMillis();
        try {
            String content = chatClient.prompt()
                    .system(system)
                    .user(prompt)
                    .call()
                    .content();

            long costMs = System.currentTimeMillis() - t0;

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("content", content);
            data.put("model", "qwen3-vl-plus");
            data.put("costMs", costMs);
            return Result.success(data);
        } catch (RuntimeException e) {
            long costMs = System.currentTimeMillis() - t0;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("error", e.getMessage());
            data.put("costMs", costMs);
            return Result.error(500, "AI 草稿生成失败：" + e.getMessage());
        }
    }
}
