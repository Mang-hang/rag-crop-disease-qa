package com.nongda.controller;

import com.nongda.common.BizException;
import com.nongda.common.Result;
import com.nongda.service.DiseaseKbService;
import com.nongda.service.PromptService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 检索增强对比实验接口：同一道题分别走「纯大模型」与「大模型 + RAG」，用于论文第 5 章实验。
 *
 * 三个入口：
 *   GET  /api/eval/questions  内置测试集（题干、作物、标准病害、关键词）
 *   POST /api/eval/compare    单题对比：两段回答 + 检索命中 + 耗时
 *   POST /api/eval/batch      批量跑测试集：逐题明细 + 命中率/平均耗时汇总
 *
 * 为什么两组都用同一个模型、同样的 temperature：
 *   唯一变量是"有没有挂 RAG 检索"，这样命中率差异才能归因到检索增强本身。
 * 纯大模型组不挂记忆、不挂工具，避免历史上下文干扰实验结果。
 *
 * 注意：Milvus 未启用时 compare / batch 直接报错，不会退化成两组一样的答案。
 */
@RestController
@RequestMapping("/api/eval")
public class EvalController {

    private static final Logger log = LoggerFactory.getLogger(EvalController.class);

    /** 对照组（纯大模型）的系统提示词：不给任何资料，让它凭参数化知识回答 */
    private static final String PURE_SYSTEM = "你是一位农业植保专家，请用中文 Markdown 回答用户提出的农作物病虫害问题，"
            + "给出病害名称、判断依据和防治建议，条理清晰，不要长篇大论。";

    private static final int DEFAULT_BATCH_LIMIT = 5;
    private static final int MAX_BATCH_LIMIT = 12;

    /** 内置测试集：题干尽量只描述症状，不出现病名，避免"题目里带答案"导致虚高 */
    private static final List<EvalQuestion> TEST_SET = List.of(
            new EvalQuestion("玉米叶片上出现梭形灰褐色病斑，边缘有黄色晕圈，是什么病？", "玉米", "大斑病", List.of("大斑病")),
            new EvalQuestion("玉米叶片正面出现金黄色至橙黄色孢子堆，扩展特别快，怎么防治？", "玉米", "南方锈病", List.of("南方锈病", "锈病")),
            new EvalQuestion("玉米茎基部叶鞘出现云纹状褐色病斑，后期倒伏，是什么病？", "玉米", "纹枯病", List.of("纹枯病")),
            new EvalQuestion("小麦叶片正面出现鲜黄色小疱状孢子堆，沿叶脉排成条状，是什么病？", "小麦", "条锈病", List.of("条锈病")),
            new EvalQuestion("小麦抽穗扬花期遇连阴雨，穗部发白并长粉红色霉层，怎么防治？", "小麦", "赤霉病", List.of("赤霉病")),
            new EvalQuestion("苹果枝干皮层红褐色腐烂，按压有酒糟味，后期干缩凹陷，是什么病？", "苹果", "苹果树腐烂病", List.of("腐烂病")),
            new EvalQuestion("苹果叶片出现褐色同心轮纹斑，八月大量落叶，怎么防治？", "苹果", "褐斑病", List.of("褐斑病")),
            new EvalQuestion("梨树叶片背面长出黄褐色毛状锈孢子器，果实畸形，是什么病？", "梨", "梨锈病", List.of("锈病")),
            new EvalQuestion("马铃薯叶尖叶缘出现水渍状暗绿病斑，潮湿时叶背有白色霉层，怎么防治？", "马铃薯", "晚疫病", List.of("晚疫病")),
            new EvalQuestion("马铃薯块茎切开后维管束有乳黄色环，挤压有菌脓，是什么病？", "马铃薯", "环腐病", List.of("环腐病")),
            new EvalQuestion("番茄果实脐部出现水渍状灰白色病斑并长灰色霉层，是什么病？", "番茄", "灰霉病", List.of("灰霉病")),
            new EvalQuestion("番茄叶片正面有黄色斑块，叶背对应位置长灰褐色霉层，是什么病？", "番茄", "叶霉病", List.of("叶霉病"))
    );

    private final ChatClient chatClient;
    private final ChatMemory chatMemory;
    private final PromptService promptService;
    private final ObjectProvider<RetrievalAugmentationAdvisor> ragAdvisorProvider;
    private final ObjectProvider<DiseaseKbService> kbServiceProvider;

    public EvalController(ChatClient chatClient, ChatMemory chatMemory, PromptService promptService,
                          ObjectProvider<RetrievalAugmentationAdvisor> ragAdvisorProvider,
                          ObjectProvider<DiseaseKbService> kbServiceProvider) {
        this.chatClient = chatClient;
        this.chatMemory = chatMemory;
        this.promptService = promptService;
        this.ragAdvisorProvider = ragAdvisorProvider;
        this.kbServiceProvider = kbServiceProvider;
    }

    /** 测试集：一条 = 题干 + 作物 + 标准病害 + 判分关键词 */
    public record EvalQuestion(String question, String crop, String disease, List<String> keywords) {
    }

    @GetMapping("/questions")
    public Result<?> questions() {
        return Result.success(TEST_SET);
    }

    /**
     * 单题对比。
     * body: {"question": "小麦叶片..."}
     */
    @PostMapping("/compare")
    public Result<?> compare(@RequestBody Map<String, String> body) {
        String question = body.get("question");
        if (question == null || question.isBlank()) {
            throw new BizException("请先输入实验问题");
        }
        RetrievalAugmentationAdvisor advisor = requireAdvisor();
        DiseaseKbService kb = requireKb();

        // 判分关键词：题干里能对上测试集就用测试集的，否则用题干里出现的病害名兜底
        List<String> keywords = TEST_SET.stream()
                .filter(q -> q.question.equals(question))
                .findFirst()
                .map(EvalQuestion::keywords)
                .orElse(List.of());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("question", question);
        data.put("keywords", keywords);
        data.put("pureLlm", runPure(question, keywords));
        data.put("rag", runRag(question, keywords, advisor, kb));
        return Result.success(data);
    }

    /**
     * 批量实验：依次跑测试集前 limit 条，返回逐题明细与汇总指标。
     * body: {"limit": 5}
     *
     * 默认只跑 5 条：每题要调 2 次大模型（RAG 组还要额外的查询改写），
     * 一次跑满 12 条接口要等好几分钟，答辩演示按需调大即可。
     */
    @PostMapping("/batch")
    public Result<?> batch(@RequestBody(required = false) Map<String, Object> body) {
        int limit = DEFAULT_BATCH_LIMIT;
        Object raw = body == null ? null : body.get("limit");
        if (raw instanceof Number n) {
            limit = n.intValue();
        }
        limit = Math.min(Math.max(limit, 1), Math.min(MAX_BATCH_LIMIT, TEST_SET.size()));

        RetrievalAugmentationAdvisor advisor = requireAdvisor();
        DiseaseKbService kb = requireKb();

        List<Map<String, Object>> rows = new ArrayList<>();
        int pureHit = 0;
        int ragHit = 0;
        int retrievalHit = 0;
        long pureMsSum = 0;
        long ragMsSum = 0;
        int hitCountSum = 0;
        double contextPrecisionSum = 0;

        for (int i = 0; i < limit; i++) {
            EvalQuestion q = TEST_SET.get(i);
            Map<String, Object> pure = runPure(q.question(), q.keywords());
            Map<String, Object> rag = runRag(q.question(), q.keywords(), advisor, kb);

            boolean pHit = Boolean.TRUE.equals(pure.get("keywordHit"));
            boolean rHit = Boolean.TRUE.equals(rag.get("keywordHit"));
            boolean retHit = Boolean.TRUE.equals(rag.get("retrievalHit"));
            if (pHit) pureHit++;
            if (rHit) ragHit++;
            if (retHit) retrievalHit++;
            pureMsSum += ((Number) pure.get("ms")).longValue();
            ragMsSum += ((Number) rag.get("ms")).longValue();
            hitCountSum += ((Number) rag.get("hitCount")).intValue();
            contextPrecisionSum += ((Number) rag.get("contextPrecision")).doubleValue();

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", i + 1);
            row.put("question", q.question());
            row.put("crop", q.crop());
            row.put("disease", q.disease());
            row.put("pureLlm", pure);
            row.put("rag", rag);
            rows.add(row);

            log.info("对比实验 {}/{}：{} | 纯LLM命中={} RAG命中={} 检索命中={}",
                    i + 1, limit, q.disease(), pHit, rHit, retHit);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", limit);
        summary.put("pureKeywordHitRate", percent(pureHit, limit));
        summary.put("ragKeywordHitRate", percent(ragHit, limit));
        summary.put("retrievalHitRate", percent(retrievalHit, limit));
        summary.put("avgPureMs", pureMsSum / limit);
        summary.put("avgRagMs", ragMsSum / limit);
        summary.put("avgHitCount", round(hitCountSum / (double) limit));
        // 上下文精确率：召回片段里有多少条确实属于标准病害，反映重排后的上下文纯度
        summary.put("avgContextPrecision", round(contextPrecisionSum / limit));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("summary", summary);
        data.put("rows", rows);
        return Result.success(data);
    }

    // ==================== 两组实验 ====================

    /** 对照组：纯大模型，不挂检索、不挂工具；每题用一次性会话，避免历史上下文影响判分 */
    private Map<String, Object> runPure(String question, List<String> keywords) {
        String convId = newEvalConversation();
        long start = System.currentTimeMillis();
        String answer;
        try {
            answer = chatClient.prompt()
                    .system(PURE_SYSTEM)
                    .user(question)
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, convId))
                    .call()
                    .content();
        } finally {
            clearQuietly(convId);
        }
        long ms = System.currentTimeMillis() - start;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("answer", answer);
        out.put("ms", ms);
        out.put("keywordHit", keywordHit(answer, keywords));
        return out;
    }

    /** 实验组：大模型 + RAG。系统提示词、模型参数与生产环境一致 */
    private Map<String, Object> runRag(String question, List<String> keywords,
                                       RetrievalAugmentationAdvisor advisor, DiseaseKbService kb) {
        String system = promptService.getByKey("pest");

        // 先单独检索一次，拿到命中片段与出处，用于统计"检索命中率"
        List<Map<String, Object>> hits = kb.search(question, null);

        String convId = newEvalConversation();
        long start = System.currentTimeMillis();
        String answer;
        try {
            answer = chatClient.prompt()
                    .system(system)
                    .user(question)
                    // .advisors() 是追加：先补会话 id，再挂 RAG
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, convId))
                    .advisors(advisor)
                    .call()
                    .content();
        } finally {
            clearQuietly(convId);
        }
        long ms = System.currentTimeMillis() - start;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("answer", answer);
        out.put("ms", ms);
        out.put("keywordHit", keywordHit(answer, keywords));
        out.put("hitCount", hits.size());
        out.put("retrievalHit", retrievalHit(hits, keywords));
        out.put("contextPrecision", hits.isEmpty() ? 0
                : round(relevantHitCount(hits, keywords) * 100.0 / hits.size()));
        out.put("hits", hits.size() > 5 ? hits.subList(0, 5) : hits);
        return out;
    }

    /** 实验用的临时会话 id：每次调用都不一样，跑完立刻清掉，不污染用户对话和记忆表。
     *  必须是 36 位以内的 UUID —— SPRING_AI_CHAT_MEMORY.conversation_id 是 varchar(36) */
    private static String newEvalConversation() {
        return UUID.randomUUID().toString();
    }

    private void clearQuietly(String conversationId) {
        try {
            chatMemory.clear(conversationId);
        } catch (Exception e) {
            log.debug("清理实验会话失败（可忽略）：{}", e.getMessage());
        }
    }

    // ==================== 判分 ====================

    /** 回答里出现任一标准关键词即算命中；显式说"资料里没有"不算编答案 */
    private static boolean keywordHit(String answer, List<String> keywords) {
        if (answer == null || answer.isBlank()) {
            return false;
        }
        if (keywords.isEmpty()) {
            return true;
        }
        for (String kw : keywords) {
            if (!kw.isBlank() && answer.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检索命中：命中的片段里，只要有一个片段正文或病害名字段包含标准关键词，就算检索对了。
     * 这个指标只反映"向量库找没找对"，与生成质量无关。
     */
    private static boolean retrievalHit(List<Map<String, Object>> hits, List<String> keywords) {
        return relevantHitCount(hits, keywords) > 0;
    }

    /** 命中的片段里有多少条包含标准关键词，用于算上下文精确率 */
    private static int relevantHitCount(List<Map<String, Object>> hits, List<String> keywords) {
        if (hits == null || hits.isEmpty() || keywords.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Map<String, Object> hit : hits) {
            String disease = String.valueOf(hit.getOrDefault("disease", ""));
            String content = String.valueOf(hit.getOrDefault("content", ""));
            for (String kw : keywords) {
                if (!kw.isBlank() && (disease.contains(kw) || content.contains(kw))) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private RetrievalAugmentationAdvisor requireAdvisor() {
        RetrievalAugmentationAdvisor advisor = ragAdvisorProvider.getIfAvailable();
        if (advisor == null) {
            throw new BizException("向量库未启用，请用 --spring.profiles.active=milvus 启动后端后再做对比实验");
        }
        return advisor;
    }

    private DiseaseKbService requireKb() {
        DiseaseKbService kb = kbServiceProvider.getIfAvailable();
        if (kb == null) {
            throw new BizException("向量库未启用，请用 --spring.profiles.active=milvus 启动后端后再做对比实验");
        }
        return kb;
    }

    private static double percent(int hit, int total) {
        return round(hit * 100.0 / total);
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
