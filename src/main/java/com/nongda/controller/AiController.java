package com.nongda.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nongda.common.BizException;
import com.nongda.common.Result;
import com.nongda.entity.User;
import com.nongda.mapper.UserMapper;
import com.nongda.service.DiseaseKbService;
import com.nongda.service.FileStorageService;
import com.nongda.service.PromptService;
import com.nongda.service.QaRecordService;
import com.nongda.tool.AdminQaTools;
import com.nongda.tool.AgriDataTools;
import com.nongda.tool.GdMapTools;
import com.nongda.tool.QaTools;
import com.nongda.util.ImageValidator;
import com.nongda.util.MimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.util.MimeType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 问答接口（带长期记忆 + 问答留痕 + 查库工具 + RAG 检索增强）。
 *
 * 四个入口：
 *   POST /api/ai/chat           文字提问（一次性返回整段答案）
 *   POST /api/ai/chat/stream    文字提问流式版（SSE 逐字返回，前端可中途停止）
 *   POST /api/ai/identify       拍照识别（上传图片，按 module 决定"识别作物"还是"诊断病害"）
 *   POST /api/ai/memory/clear   清空当前场景的记忆（前端"新对话"按钮）
 *
 * 记忆：会话 id 由后端从 token 换出的 userId + module 拼成，前端不用传，也就造不了假。
 * 留痕：每次问答成功/失败/中途停止都往 t_qa_record 写一条，给后台和 AI 查库工具用。
 * RAG：只有 pest 场景（病虫害诊断）挂 RetrievalAugmentationAdvisor 做检索增强，
 *      检索范围是山西主要作物（玉米、小麦、苹果、梨、马铃薯、番茄）病虫害知识库；
 *      其它场景走通用回答，不进检索，省时间也省 token。
 *      用 ObjectProvider 拿 advisor——默认 profile 下 advisor Bean 不存在，
 *      病虫害场景会在 try/catch 里降级为普通问答。
 */
@RestController
@RequestMapping("/api/ai")
public class AiController {

    private static final Logger log = LoggerFactory.getLogger(AiController.class);

    /** 只有这个场景需要挂 RAG advisor；其它场景走通用回答，省时间省 token */
    private static final String RAG_MODULE = "pest";

    private final ChatClient chatClient;
    private final ChatMemory chatMemory;
    private final PromptService promptService;
    private final QaRecordService qaRecordService;
    private final FileStorageService fileStorageService;
    private final QaTools qaTools;
    private final GdMapTools gdMapTools;
    private final AgriDataTools agriDataTools;
    private final AdminQaTools adminQaTools;
    /** SkillsTool 的产物：不是 @Component，是 SkillConfig 里的 @Bean，所以必须按名字注入 */
    private final ToolCallback skillsTool;
    private final UserMapper userMapper;
    /** ObjectProvider：默认 profile（vectorstore.type=none）下 advisor Bean 不存在 */
    private final ObjectProvider<RetrievalAugmentationAdvisor> ragAdvisorProvider;
    /** 知识库 Bean 同样只在 milvus profile 下存在，用它单独检索一次拿"资料出处" */
    private final ObjectProvider<DiseaseKbService> kbServiceProvider;
    /** 把出处列表序列化成 SSE 的一行 JSON。
     *  自己 new：Spring Boot 4 默认装配的是 Jackson 3（tools.jackson），
     *  com.fasterxml 的 ObjectMapper 不再是自动配置的 Bean，注入会启动失败 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 回答底部最多挂 4 条出处，多了会挤占气泡空间 */
    private static final int MAX_SOURCES = 4;

    public AiController(ChatClient chatClient, ChatMemory chatMemory, PromptService promptService,
                        QaRecordService qaRecordService, FileStorageService fileStorageService,
                        QaTools qaTools, GdMapTools gdMapTools, AgriDataTools agriDataTools,
                        AdminQaTools adminQaTools, @Qualifier("skillsTool") ToolCallback skillsTool,
                        UserMapper userMapper,
                        ObjectProvider<RetrievalAugmentationAdvisor> ragAdvisorProvider,
                        ObjectProvider<DiseaseKbService> kbServiceProvider) {
        this.chatClient = chatClient;
        this.chatMemory = chatMemory;
        this.promptService = promptService;
        this.qaRecordService = qaRecordService;
        this.fileStorageService = fileStorageService;
        this.qaTools = qaTools;
        this.gdMapTools = gdMapTools;
        this.agriDataTools = agriDataTools;
        this.adminQaTools = adminQaTools;
        this.skillsTool = skillsTool;
        this.userMapper = userMapper;
        this.ragAdvisorProvider = ragAdvisorProvider;
        this.kbServiceProvider = kbServiceProvider;
    }

    /**
     * 文字提问（一次性返回）。
     * 前端发 { "module": "pest", "message": "小麦条锈病什么时候防" }
     */
    @PostMapping("/chat")
    public Result<?> chat(@RequestAttribute("userId") Long userId,
                          @RequestBody Map<String, String> body) {
        String message = body.get("message");
        String module = orDefault(body.get("module"), "free");

        if (message == null || message.isBlank()) {
            throw new BizException("想问点什么呀？问题不能为空");
        }

        String system = promptService.getByKey(module);

        try {
            String answer;

            if (RAG_MODULE.equals(module)) {
                // 病虫害诊断场景：尝试 RAG，advisor 不存在或检索失败都降级为普通问答
                answer = callWithRag(userId, system, message);
            } else {
                // 其它场景：只挂记忆 + 工具，不进检索
                answer = callNormal(userId, system, message, module);
            }

            qaRecordService.record(userId, module, "chat", message, answer, null, true, null);

            // 一次性接口也带上出处，方便 Apifox / 论文里直接看到"答案从哪来"
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("answer", answer);
            data.put("sources", sourcesOf(module, message));
            return Result.success(data);
        } catch (RuntimeException e) {
            qaRecordService.record(userId, module, "chat", message, null, null, false, e.getMessage());
            throw e;
        }
    }

    /**
     * 文字提问（流式 SSE 版）：逐段返回，前端边收边渲染，还能中途断开。
     *
     * 除正文外，最先发一帧 event=sources 的 JSON（检索命中的资料出处），
     * 前端据此在气泡底部渲染"资料出处"标签；未启用向量库时这一帧直接不发。
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStream(@RequestAttribute("userId") Long userId,
                                                    @RequestBody Map<String, String> body) {
        String message = body.get("message");
        String module = orDefault(body.get("module"), "free");

        if (message == null || message.isBlank()) {
            return Flux.error(new BizException("想问点什么呀？问题不能为空"));
        }

        String system = promptService.getByKey(module);
        StringBuilder full = new StringBuilder();

        var base = promptWithTools(userId, system, message, module);

        // 只有 pest 场景挂 advisor；且 advisor 必须存在（milvus profile 下才有）
        RetrievalAugmentationAdvisor ragAdvisor = ragAdvisorProvider.getIfAvailable();
        if (RAG_MODULE.equals(module) && ragAdvisor != null) {
            base = base.advisors(ragAdvisor);
        } else if (RAG_MODULE.equals(module) && ragAdvisor == null) {
            log.warn("RAG advisor 不存在（当前 profile 不是 milvus），病虫害诊断场景流式问答降级为普通回答");
        }

        Flux<ServerSentEvent<String>> content = base.stream()
                .content()
                .doOnNext(full::append)
                .map(chunk -> ServerSentEvent.builder(chunk).event("message").build())
                .doOnComplete(() ->
                        qaRecordService.record(userId, module, "chat", message, full.toString(), null, true, null))
                .doOnError(e ->
                        qaRecordService.record(userId, module, "chat", message, full.toString(), null, false, e.getMessage()))
                .doOnCancel(() ->
                        qaRecordService.record(userId, module, "chat", message,
                                full + "\n\n[用户停止了生成]", null, true, null));

        // 出处帧要在正文之前发出，所以单独拼在流首
        Flux<ServerSentEvent<String>> head = sourcesFrame(module, message);
        return Flux.concat(head, content);
    }

    /**
     * 拍照识别：上传图片，按 module 决定用哪套提示词。
     */
    @PostMapping("/identify")
    public Result<?> identify(@RequestAttribute("userId") Long userId,
                              @RequestParam("file") MultipartFile file,
                              @RequestParam(value = "module", defaultValue = "crop") String module) {
        if (file == null || file.isEmpty()) {
            throw new BizException("请先选择一张照片");
        }

        ImageValidator.check(file);
        String imageUrl = fileStorageService.saveImage(file, userId);

        String system = promptService.getByKey(module);
        MimeType mimeType = MimeUtil.resolveImageMime(file);
        String fileName = orDefault(file.getOriginalFilename(), "未命名图片");
        String question = "上传图片：" + fileName;

        try {
            String answer = chatClient.prompt()
                    .system(system)
                    .user(u -> u.text("请看这张照片。")
                            .media(mimeType, file.getResource()))
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId(userId, module)))
                    .call()
                    .content();

            qaRecordService.record(userId, module, "identify", question, answer, imageUrl, true, null);
            return Result.success(Map.of("answer", answer, "imagePath", imageUrl));
        } catch (RuntimeException e) {
            qaRecordService.record(userId, module, "identify", question, null, imageUrl, false, e.getMessage());
            throw e;
        }
    }

    /**
     * 清空当前场景的记忆（前端"新对话"按钮）。
     * 只清框架记忆表，t_qa_record 台账不动。
     */
    @PostMapping("/memory/clear")
    public Result<Void> clearMemory(@RequestBody(required = false) Map<String, String> body,
                                    @RequestAttribute("userId") Long userId) {
        String module = orDefault(body == null ? null : body.get("module"), "free");
        chatMemory.clear(conversationId(userId, module));
        return Result.success();
    }

    // ==================== 私有辅助 ====================

    /** 把出处列表包成一帧 SSE；没有出处就返回空流，前端不会收到多余事件 */
    private Flux<ServerSentEvent<String>> sourcesFrame(String module, String message) {
        List<Map<String, Object>> sources = sourcesOf(module, message);
        if (sources.isEmpty()) {
            return Flux.empty();
        }
        try {
            String json = objectMapper.writeValueAsString(sources);
            return Flux.just(ServerSentEvent.builder(json).event("sources").build());
        } catch (Exception e) {
            log.warn("序列化资料出处失败，本次不展示出处：{}", e.getMessage());
            return Flux.empty();
        }
    }

    /**
     * 检索命中片段 → 前端可渲染的出处卡片。
     *
     * 和 EvalController 的做法一致：单独查一次向量库，拿到 file / disease / section / score，
     * 只截一小段正文做悬浮提示。查库失败不影响回答，最多是这一轮没有出处标签。
     */
    private List<Map<String, Object>> sourcesOf(String module, String message) {
        if (!RAG_MODULE.equals(module)) {
            return List.of();
        }
        DiseaseKbService kb = kbServiceProvider.getIfAvailable();
        if (kb == null) {
            return List.of();
        }
        try {
            List<Map<String, Object>> hits = kb.search(message, null);
            List<Map<String, Object>> sources = new ArrayList<>();
            for (Map<String, Object> hit : hits) {
                if (sources.size() >= MAX_SOURCES) {
                    break;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("file", str(hit.get("source")));
                item.put("disease", str(hit.get("disease")));
                item.put("section", str(hit.get("section")));
                Object score = hit.get("score");
                item.put("score", score instanceof Number n ? Math.round(n.doubleValue() * 100) / 100.0 : null);
                item.put("snippet", snippet(str(hit.get("content"))));
                sources.add(item);
            }
            return sources;
        } catch (Exception e) {
            log.warn("检索资料出处失败（不影响回答）：{}", e.getMessage());
            return List.of();
        }
    }

    /** 正文片段：去掉开头的【病害 / 小节】标记，压平换行，最多留 120 字 */
    private static String snippet(String content) {
        if (content == null || content.isBlank()) {
            return "";
        }
        String text = content.replaceFirst("^【[^】]*】\\s*", "").replaceAll("\\s+", " ").trim();
        return text.length() <= 120 ? text : text.substring(0, 120) + "…";
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    /** 普通问答：只挂记忆 Advisor + 工具，不进检索（所有非病虫害场景都走这里） */
    private String callNormal(Long userId, String system, String message, String module) {
        return promptWithTools(userId, system, message, module)
                .call()
                .content();
    }

    /**
     * 病虫害诊断问答：先尝试挂 RAG advisor；advisor 不存在或检索抛异常都降级为普通问答。
     * 注意：整个 try/catch 是在 chat() 方法的外层 try 里又套一层，
     * 目的是让"病虫害场景 RAG 挂了"只降级它自己，不把整个应用拉崩。
     */
    private String callWithRag(Long userId, String system, String message) {
        RetrievalAugmentationAdvisor ragAdvisor = ragAdvisorProvider.getIfAvailable();
        if (ragAdvisor == null) {
            // advisor Bean 不存在 = 当前 profile 不是 milvus，直接降级
            log.warn("RAG advisor 不存在（当前 profile 不是 milvus），病虫害诊断场景降级为普通问答");
            return "(知识库暂未启用，以下是通用回答)\n"
                    + callNormal(userId, system, message, RAG_MODULE);
        }
        try {
            return promptWithTools(userId, system, message, RAG_MODULE)
                    // 先挂记忆参数，再追加 RAG advisor——.advisors() 是追加不是覆盖
                    .advisors(ragAdvisor)
                    .call()
                    .content();
        } catch (Exception e) {
            // Milvus 没开、embedding 欠费、vectorStore 挂了 —— 病虫害场景单独降级
            log.warn("病虫害知识库检索失败，降级为普通问答：{}", e.getMessage());
            return "(知识库暂时连不上，以下是通用回答)\n"
                    + callNormal(userId, system, message, RAG_MODULE);
        }
    }

    /**
     * 统一构建带工具与记忆的 prompt。所有场景（普通问答、病虫害 RAG、流式）都从这里出，
     * 保证"挂哪些工具、带什么身份"只有一处定义，不会出现某个入口漏挂的情况。
     *
     * 按角色裁剪工具是本次任务的核心：
     *   - 普通工具（查自己历史、高德三件套、本地行情、技能）人人都有；
     *   - 管理员工具单独一组，只给 admin 挂。普通用户的模型连这个工具名都看不到，
     *     自然不会去调、也不会在回答里暗示"我有但你没权限"。
     */
    private ChatClient.ChatClientRequestSpec promptWithTools(Long userId, String system,
                                                             String message, String module) {
        User user = userMapper.selectById(userId);
        String role = (user == null || user.getRole() == null || user.getRole().isBlank())
                ? "user" : user.getRole();

        var spec = chatClient.prompt()
                .system(system)
                .user(message)
                .tools(qaTools, gdMapTools, agriDataTools)
                // 技能单独 .tools()：.tools() 是追加不是覆盖
                .tools(skillsTool)
                .toolContext(Map.of("userId", userId, "role", role))
                // AiConfig 里已经用 defaultAdvisors 挂了记忆 Advisor；这里用 .advisors() 追加参数，
                // 记忆不会被覆盖。
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId(userId, module)));

        if ("admin".equals(role)) {
            spec = spec.tools(adminQaTools);
        }
        return spec;
    }

    /** 会话 id：用户 id + 下划线 + 模块，保证"张三记不到李四的对话里""病虫害不会跑到土壤里" */
    private static String conversationId(Long userId, String module) {
        return userId + "_" + module;
    }

    /** 判空小工具：null / 空串 / 空格 都用默认值 */
    private static String orDefault(String s, String def) {
        return (s == null || s.isBlank()) ? def : s;
    }
}
