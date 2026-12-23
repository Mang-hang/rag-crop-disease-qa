package com.nongda.controller;

import com.nongda.common.BizException;
import com.nongda.common.Result;
import com.nongda.service.DiseaseKbService;
import com.nongda.service.KnowledgeService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 后台：知识库灌库。
 * 路径在 /api/admin/** 下，已经被 AdminInterceptor 拦过，进来说明是管理员。
 */
@RestController
@RequestMapping("/api/admin/knowledge")
public class AdminKnowledgeController {

    private final KnowledgeService knowledgeService;
    /** 只有 milvus profile 下才有这个 Bean */
    private final ObjectProvider<DiseaseKbService> diseaseKbProvider;

    public AdminKnowledgeController(KnowledgeService knowledgeService,
                                    ObjectProvider<DiseaseKbService> diseaseKbProvider) {
        this.knowledgeService = knowledgeService;
        this.diseaseKbProvider = diseaseKbProvider;
    }

    /**
     * 把最近的历史问答灌进 Milvus（Attu 里马上就能看到 agri_knowledge 集合有数据）。
     * POST /api/admin/knowledge/ingest?limit=200
     */
    @PostMapping("/ingest")
    public Result<Map<String, Object>> ingest(@RequestParam(defaultValue = "200") int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 1000);
        int written = knowledgeService.ingestFromQaRecords(safeLimit);

        Map<String, Object> data = new HashMap<>();
        data.put("written", written);
        data.put("collection", "agri_knowledge");
        return Result.success(data);
    }

    /**
     * 删集合重灌 pest_kb：改完 resources/kb/*.md 后调用，不用手动去 Attu 删集合。
     * POST /api/admin/knowledge/reload
     */
    @PostMapping("/reload")
    public Result<Map<String, Object>> reload() {
        DiseaseKbService kb = diseaseKbProvider.getIfAvailable();
        if (kb == null) {
            throw new BizException("向量库未启用，请用 --spring.profiles.active=milvus 启动后端");
        }
        return Result.success(kb.reload());
    }
}
