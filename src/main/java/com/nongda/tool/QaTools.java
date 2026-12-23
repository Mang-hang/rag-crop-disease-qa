package com.nongda.tool;

import com.nongda.service.KnowledgeService;
import com.nongda.service.QaRecordService;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 给 AI 用的 "查库工具" 集合（Function Calling）。
 *
 * 原理一句话：把这些方法的名字和说明发给大模型，模型判断 "这个问题需要查库" 时，
 * 自己决定调用哪个方法、传什么参数；Spring AI 收到调用请求后执行方法，
 * 把返回的文本再发给模型，模型据此组织出最终回答。
 *
 * 两条安全底线：
 *   1. userId / role 都从 ToolContext 里拿 —— 后端在每次请求时塞进去的，来自 token，
 *      模型改不了、骗不了。绝不能让模型自己传 "我要查谁的 id"；
 *   2. 管理员工具在方法体里第一行就校验 role，不是 admin 直接返回拒绝文本，
 *      模型拿到的只是这句话，什么数据都查不到。
 */
@Component
public class QaTools {

    private final QaRecordService qaRecordService;
    private final KnowledgeService knowledgeService;

    public QaTools(QaRecordService qaRecordService, KnowledgeService knowledgeService) {
        this.qaRecordService = qaRecordService;
        this.knowledgeService = knowledgeService;
    }

    /**
     * 工具四：农业知识库语义检索（Milvus 向量库）。
     * 向量库没启用时返回一句 "未启用"，模型会如实告诉用户，不会报错。
     */
    @Tool(name = "searchKnowledgeBase",
            description = "检索农业知识库。当用户询问具体的种植、病虫害防治、施肥等农业技术问题，或想参考平台以前解答过的内容时调用")
    public String searchKnowledgeBase(
            @ToolParam(description = "检索关键词或整句问题，比如：番茄叶子发黄怎么办") String query) {
        return knowledgeService.searchAsText(query, 3);
    }

    /**
     * 工具一（任务五）：查当前用户自己的问答历史。
     *
     * @Tool 的 description 是写给模型看的 "说明书"，典型问法写进去，模型触发才准。
     * @ToolParam(required = false)：用户可能说 "查我最近的记录"，也可能说 "查最近 20 条"。
     * 最后一个参数 ToolContext 是框架专用，不会出现在发给模型的参数定义里。
     */
    @Tool(name = "queryMyHistory",
            description = "查询当前登录用户自己的问答历史记录（按时间从新到旧）。当用户问「我之前问过什么」「我的历史记录」「我上次问了啥」这类问题时调用")
    public String queryMyHistory(
            @ToolParam(description = "最多返回几条，不传默认 10 条，最大 50", required = false) Integer limit,
            ToolContext toolContext) {

        // 身份从工具上下文里拿（后端从 token 换出来的），不信模型
        Long userId = (Long) toolContext.getContext().get("userId");
        int n = (limit == null || limit <= 0) ? 10 : Math.min(limit, 50);

        return qaRecordService.myHistoryText(userId, n);
    }
}
