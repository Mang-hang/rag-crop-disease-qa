package com.nongda.service;

import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 带重排的病虫害检索器。
 *
 * 普通向量检索只按相似度取 top-k，农业问题里经常出现：
 *   - 同一种病的多个小节挤占名额，其它候选病完全进不来；
 *   - 用户问"怎么防治"，捞回来的却全是"症状识别"；
 *   - 相似度接近的片段顺序不稳定。
 *
 * 这里先多取一些候选（top-k × candidate-multiplier），再做三件事：
 *   1. 去重：同一段正文只保留一次；
 *   2. 按病害聚簇：同一病害最多先拿 3 段，然后第二名 2 段、其余 1 段，保证上下文既有重点又不片面；
 *   3. 按问题意图加权：问防治就优先"防治措施"，问症状就优先"症状识别"，问发生就优先"发生规律"。
 *
 * 只在 milvus profile 下生效，和 VectorStore 的生命周期保持一致。
 */
@Component
@ConditionalOnProperty(name = "spring.ai.vectorstore.type", havingValue = "milvus")
public class DiseaseDocumentRetriever implements DocumentRetriever {

    /** 每个病害在小节选择上的意图 */
    private enum Intent {
        SYMPTOM, CONTROL, OCCURRENCE, NONE
    }

    private final VectorStore vectorStore;
    private final int defaultTopK;
    private final double similarityThreshold;
    private final int candidateMultiplier;

    public DiseaseDocumentRetriever(VectorStore vectorStore,
                                    @Value("${app.rag.top-k:6}") int defaultTopK,
                                    @Value("${app.rag.similarity-threshold:0.3}") double similarityThreshold,
                                    @Value("${app.rag.candidate-multiplier:3}") int candidateMultiplier) {
        this.vectorStore = vectorStore;
        this.defaultTopK = defaultTopK;
        this.similarityThreshold = similarityThreshold;
        this.candidateMultiplier = Math.max(candidateMultiplier, 1);
    }

    @Override
    public List<Document> retrieve(Query query) {
        return retrieve(query.text(), defaultTopK);
    }

    /**
     * 对外暴露带 topK 的版本，检索演示接口和对比实验都用它，
     * 保证"页面看到的命中片段"和"模型实际拿到的上下文"是同一套排序。
     */
    public List<Document> retrieve(String query, int topK) {
        int k = topK <= 0 ? defaultTopK : topK;
        int candidates = Math.min(Math.max(k * candidateMultiplier, k), 30);

        List<Document> docs = vectorStore.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(candidates)
                .similarityThreshold(similarityThreshold)
                .build());
        return rerank(docs, query, k);
    }

    // ==================== 重排 ====================

    static List<Document> rerank(List<Document> candidates, String query, int topK) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Intent intent = detectIntent(query);

        // 1. 去重 + 打意图分，保持每个 Document 的调整后分数
        Map<Document, Double> adjusted = new LinkedHashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Document doc : candidates) {
            if (!seen.add(doc.getText())) {
                continue;
            }
            adjusted.put(doc, scoreOf(doc) + intentBonus(doc, intent));
        }
        if (adjusted.isEmpty()) {
            return List.of();
        }

        // 2. 按病害聚簇，簇内按调整后分数降序，簇间按最高分降序
        Map<String, List<Document>> groups = new LinkedHashMap<>();
        for (Document doc : adjusted.keySet()) {
            groups.computeIfAbsent(groupKey(doc), key -> new ArrayList<>()).add(doc);
        }
        for (List<Document> group : groups.values()) {
            group.sort((a, b) -> Double.compare(adjusted.get(b), adjusted.get(a)));
        }
        List<List<Document>> sortedGroups = new ArrayList<>(groups.values());
        sortedGroups.sort((a, b) -> Double.compare(adjusted.get(b.get(0)), adjusted.get(a.get(0))));

        // 3. 保底：原始相似度第一名的病害至少保留 2 段。
        //    意图加权只应调整顺序，不能把最像的那条病害整体挤出去（否则会出现"检索没命中"）。
        List<Document> selected = new ArrayList<>();
        Set<Document> used = new LinkedHashSet<>();
        Document rawTop = adjusted.keySet().stream()
                .max((a, b) -> Double.compare(scoreOf(a), scoreOf(b)))
                .orElse(null);
        String protectedKey = rawTop == null ? null : groupKey(rawTop);
        if (protectedKey != null && groups.containsKey(protectedKey)) {
            int taken = 0;
            for (Document doc : groups.get(protectedKey)) {
                if (taken >= 2 || selected.size() >= topK) {
                    break;
                }
                if (used.add(doc)) {
                    selected.add(doc);
                    taken++;
                }
            }
        }

        // 4. 其余病害按 2/2/1 的名额补，保证上下文既有重点又覆盖不同病害
        for (int i = 0; i < sortedGroups.size() && selected.size() < topK; i++) {
            int cap = i <= 1 ? 2 : 1;
            int taken = 0;
            for (Document doc : sortedGroups.get(i)) {
                if (taken >= cap || selected.size() >= topK) {
                    break;
                }
                if (used.add(doc)) {
                    selected.add(doc);
                    taken++;
                }
            }
        }

        // 5. 候选病害不够多时，用剩余片段按分数补满 topK
        if (selected.size() < topK) {
            List<Document> rest = new ArrayList<>(adjusted.keySet());
            rest.sort((a, b) -> Double.compare(adjusted.get(b), adjusted.get(a)));
            for (Document doc : rest) {
                if (selected.size() >= topK) {
                    break;
                }
                if (used.add(doc)) {
                    selected.add(doc);
                }
            }
        }
        return selected;
    }

    private static double scoreOf(Document doc) {
        Double score = doc.getScore();
        return score == null ? 0 : score;
    }

    private static String groupKey(Document doc) {
        Object disease = doc.getMetadata().get("disease");
        if (disease != null && !String.valueOf(disease).isBlank()) {
            return String.valueOf(disease);
        }
        Object source = doc.getMetadata().get("source");
        return source == null ? "unknown" : String.valueOf(source);
    }

    private static Intent detectIntent(String query) {
        if (query == null || query.isBlank()) {
            return Intent.NONE;
        }
        if (containsAny(query, "防治", "怎么治", "如何治", "用药", "打药", "喷药", "药剂", "治疗", "控制")) {
            return Intent.CONTROL;
        }
        if (containsAny(query, "症状", "什么病", "识别", "病斑", "表现", "诊断", "是什么", "怎么回事")) {
            return Intent.SYMPTOM;
        }
        if (containsAny(query, "发生", "原因", "规律", "为什么", "条件", "流行")) {
            return Intent.OCCURRENCE;
        }
        return Intent.NONE;
    }

    private static double intentBonus(Document doc, Intent intent) {
        if (intent == Intent.NONE) {
            return 0;
        }
        Object section = doc.getMetadata().get("section");
        String name = section == null ? "" : String.valueOf(section);
        return switch (intent) {
            case CONTROL -> name.contains("防治") ? 0.03 : 0;
            case SYMPTOM -> name.contains("症状") || name.contains("识别") ? 0.03 : 0;
            case OCCURRENCE -> name.contains("发生") || name.contains("规律") ? 0.03 : 0;
            case NONE -> 0;
        };
    }

    private static boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
