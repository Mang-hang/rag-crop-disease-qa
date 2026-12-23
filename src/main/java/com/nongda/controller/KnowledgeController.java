package com.nongda.controller;

import com.nongda.common.Result;
import com.nongda.service.KnowledgeService;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识库检索接口（普通登录用户可用）。
 *
 * 说明：向量库默认关闭；只有以 --spring.profiles.active=milvus 启动时才真正可用。
 * 未启用时 status 返回 enabled=false，search 返回明确提示，不会 500。
 */
@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;

    public KnowledgeController(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    /** 前端/Attu 联调前的自检：向量库到底通没通 */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        Map<String, Object> data = new HashMap<>();
        data.put("enabled", knowledgeService.available());
        data.put("collection", "agri_knowledge");
        return Result.success(data);
    }

    /** 语义检索：GET /api/knowledge/search?q=番茄叶子发黄&topK=3 */
    @GetMapping("/search")
    public Result<List<Map<String, Object>>> search(@RequestParam String q,
                                                    @RequestParam(defaultValue = "3") int topK) {
        return Result.success(knowledgeService.search(q, topK));
    }
}
