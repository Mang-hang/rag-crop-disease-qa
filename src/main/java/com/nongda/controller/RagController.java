package com.nongda.controller;

import com.nongda.common.BizException;
import com.nongda.common.Result;
import com.nongda.service.DiseaseKbService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 病虫害知识库"体检"接口（教学用途 > 业务用途）。
 *
 * 讲课时最常被问的一句是"你怎么证明答案是查出来的，不是模型编的" ——
 * 现场调 /api/ai/rag/search，把命中的段落、相似度、文件名打出来，
 * 再对照对话回答里的【资料1】【资料2】，一目了然。
 *
 * DiseaseKbService 只在 milvus profile 下才创建，这里用 ObjectProvider 拿。
 */
@RestController
@RequestMapping("/api/ai/rag")
public class RagController {

    private final ObjectProvider<DiseaseKbService> kbServiceProvider;

    public RagController(ObjectProvider<DiseaseKbService> kbServiceProvider) {
        this.kbServiceProvider = kbServiceProvider;
    }

    /**
     * 知识库信息：collection 名、向量条数、当前状态。
     * Milvus 没开 / address 不对时不抛 500，给一个能看懂的状态。
     */
    @GetMapping("/info")
    public Result<?> info() {
        Map<String, Object> data = new LinkedHashMap<>();
        DiseaseKbService svc = kbServiceProvider.getIfAvailable();

        if (svc == null) {
            // milvus profile 没开，VectorStore/DiseaseKbService 都不存在
            data.put("collection", "pest_kb");
            data.put("vectors", 0);
            data.put("status", "当前 profile 未激活 milvus，向量库 Bean 不存在");
            return Result.success(data);
        }

        data.put("collection", svc.getCollectionName());
        try {
            data.put("vectors", svc.rowCount());
            data.put("status", "ok");
        } catch (Exception e) {
            data.put("vectors", 0);
            data.put("status", "milvus 连接失败：" + e.getMessage());
        }
        return Result.success(data);
    }

    /**
     * 只检索、不生成。
     *
     * body: {"query": "小麦条锈病什么时候防", "topK": 3}
     * 返回：命中片段列表，每条带 content、score、source（文件名）、disease、section
     */
    @PostMapping("/search")
    public Result<?> search(@RequestBody Map<String, Object> body) {
        DiseaseKbService svc = kbServiceProvider.getIfAvailable();
        if (svc == null) {
            throw new BizException("向量库未启用，请用 --spring.profiles.active=milvus 启动后端");
        }

        String query = body.get("query") == null ? null : String.valueOf(body.get("query"));
        if (query == null || query.isBlank()) {
            throw new BizException("请先输入要检索的内容");
        }

        Integer topK = null;
        Object raw = body.get("topK");
        if (raw instanceof Number n) {
            topK = n.intValue();
        }

        List<Map<String, Object>> hits = svc.search(query, topK);
        return Result.success(Map.of("count", hits.size(), "hits", hits));
    }
}
