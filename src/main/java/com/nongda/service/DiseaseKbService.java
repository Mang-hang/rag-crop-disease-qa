package com.nongda.service;

import io.milvus.client.MilvusServiceClient;
import io.milvus.grpc.GetCollectionStatisticsResponse;
import io.milvus.param.R;
import io.milvus.param.collection.DropCollectionParam;
import io.milvus.param.collection.FlushParam;
import io.milvus.param.collection.GetCollectionStatisticsParam;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.milvus.MilvusVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 农作物病虫害知识库：负责"把 md 灌进 Milvus"和"检索给外部看"。
 *
 * 知识库覆盖山西主要作物：玉米、小麦、苹果、梨、马铃薯、番茄。
 *
 * 灌库只在启动时做一次，判断依据是 Milvus 里 collection 的条数：
 *   0 条  → 说明是空库，读 resources/kb/*.md 灌进去；
 *   > 0   → 已经有数据，跳过（重启不会重复灌，也不会重复烧 embedding 的 token）。
 *
 * 只在 milvus profile 下生效；默认 profile（vectorstore.type=none）下这个 Bean 不创建，
 * 病虫害诊断场景在 AiController 里会降级为普通问答。
 */
@Service
@ConditionalOnProperty(name = "spring.ai.vectorstore.type", havingValue = "milvus")
public class DiseaseKbService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DiseaseKbService.class);

    /** 单个小节超过这么多字符，再交给 TokenTextSplitter 二次切分 */
    private static final int SECTION_SPLIT_LIMIT = 600;
    /** DashScope embedding 单次最多收 10 条，一次塞太多会报 batch size is invalid */
    private static final int EMBED_BATCH_SIZE = 10;

    private final VectorStore vectorStore;
    private final MilvusServiceClient milvusClient;
    private final DiseaseDocumentRetriever documentRetriever;
    private final String collectionName;

    public DiseaseKbService(VectorStore vectorStore,
                            MilvusServiceClient milvusClient,
                            DiseaseDocumentRetriever documentRetriever,
                            @Value("${spring.ai.vectorstore.milvus.collection-name:pest_kb}") String collectionName) {
        this.vectorStore = vectorStore;
        this.milvusClient = milvusClient;
        this.documentRetriever = documentRetriever;
        this.collectionName = collectionName;
    }

    // ==================== 启动时灌库 ====================

    @Override
    public void run(ApplicationArguments args) {
        // 注意：整段用 try-catch 兜住。Milvus 连不上时只是 log.warn 一下，
        // 登录、普通问答、图片识别这些不依赖 RAG 的功能必须照常可用。
        try {
            long rows = rowCount();
            log.info("农作物病虫害知识库  collection=[{}] 当前向量条数：{}", collectionName, rows);
            if (rows == 0) {
                int count = importKnowledgeBase();
                log.info("知识库为空，已导入 {} 条向量（来自 resources/kb/*.md）", count);
            } else {
                log.info("知识库已有数据，跳过导入；改过 md 想重灌请删掉 collection {} 再重启", collectionName);
            }
        } catch (Exception e) {
            log.warn("向量库初始化失败，RAG 功能暂不可用（登录/普通问答不受影响）：{}", e.getMessage());
        }
    }

    /**
     * 统计 collection 里的实体条数。用 Milvus 原生客户端拿统计信息，
     * 比自己写一次相似度查询更准（空库时查询会直接报错）。
     */
    public long rowCount() {
        R<GetCollectionStatisticsResponse> resp = milvusClient.getCollectionStatistics(
                GetCollectionStatisticsParam.newBuilder()
                        .withCollectionName(collectionName)
                        .build());
        if (resp == null || resp.getData() == null) {
            return 0;
        }
        for (io.milvus.grpc.KeyValuePair kv : resp.getData().getStatsList()) {
            if ("row_count".equals(kv.getKey())) {
                try {
                    return Long.parseLong(kv.getValue());
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /** 当前使用的 collection 名，给 /api/ai/rag/info 展示 */
    public String getCollectionName() {
        return collectionName;
    }

    /**
     * 删库重灌：修改 resources/kb/*.md 后不用手动去 Attu 删集合，
     * 管理员调用 POST /api/admin/knowledge/reload 即可。
     */
    public synchronized Map<String, Object> reload() {
        long before = rowCount();
        if (before > 0) {
            R<?> drop = milvusClient.dropCollection(DropCollectionParam.newBuilder()
                    .withCollectionName(collectionName)
                    .build());
            if (drop == null || drop.getStatus() != 0) {
                throw new IllegalStateException("删除集合失败：" + (drop == null ? "无响应" : drop.getMessage()));
            }
        }
        try {
            // Spring AI 只在启动时按 initialize-schema 建集合；运行时删掉后必须手动重建，
            // 否则 add 会报 "can't find collection"。
            if (vectorStore instanceof MilvusVectorStore milvusVectorStore) {
                milvusVectorStore.afterPropertiesSet();
            }
            int imported = importKnowledgeBase();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("dropped", before);
            data.put("imported", imported);
            data.put("total", rowCount());
            return data;
        } catch (Exception e) {
            throw new IllegalStateException("知识库重灌失败：" + e.getMessage(), e);
        }
    }

    /**
     * 读 resources/kb/*.md，按文件名排序，切分、向量化、写进 Milvus。
     */
    private int importKnowledgeBase() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources("classpath:kb/*.md");
        if (resources.length == 0) {
            log.warn("没找到 resources/kb/*.md，知识库导入跳过");
            return 0;
        }
        // Arrays.sort 按文件名排，让灌库顺序固定，重灌结果可复现
        Arrays.sort(resources, Comparator.comparing(Resource::getFilename));

        List<Document> all = new ArrayList<>();
        for (Resource resource : resources) {
            String raw = StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
            List<Document> docs = splitToDocuments(resource.getFilename(), raw);
            all.addAll(docs);
            log.debug("{} → {} 段", resource.getFilename(), docs.size());
        }
        if (all.isEmpty()) {
            return 0;
        }

        // 分批写库：一条 add 会把整批文本一起送去向量化，百炼 embedding 单次最多 10 条
        for (int i = 0; i < all.size(); i += EMBED_BATCH_SIZE) {
            int end = Math.min(i + EMBED_BATCH_SIZE, all.size());
            vectorStore.add(all.subList(i, end));
            log.debug("已写入 {}/{} 条向量", end, all.size());
        }

        // 手动刷一次盘，保证灌完立刻能查到（Milvus 默认异步落盘）
        milvusClient.flush(FlushParam.newBuilder()
                .withCollectionNames(List.of(collectionName))
                .build());

        return all.size();
    }

    /**
     * 把一篇 md 拆成若干 Document：一级标题当"病害名"，二级标题当"小节名"。
     * 一个文件里可以写多种病害，遇到新的一级标题先把上一种病害的正文收尾。
     * 每段正文开头加【病害名 / 小节名】，否则检索时模型分不清这一段讲的是哪种病。
     */
    private List<Document> splitToDocuments(String filename, String raw) {
        String crop = cropOf(filename);
        String disease = "";
        String section = "概述";
        StringBuilder body = new StringBuilder();
        List<Document> docs = new ArrayList<>();
        int sectionIndex = 0;

        for (String line : raw.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("# ")) {
                // 新病害开始：先把上一种病害最后一个小节收尾，避免内容串味
                flushSection(filename, crop, disease, section, body, sectionIndex++, docs);
                disease = trimmed.substring(2).trim();
                section = "概述";
                continue;
            }
            if (trimmed.startsWith("## ")) {
                flushSection(filename, crop, disease, section, body, sectionIndex++, docs);
                section = trimmed.substring(3).trim();
                continue;
            }
            body.append(line).append("\n");
        }
        // 文件读完后把最后一个小节也 flush 掉
        flushSection(filename, crop, disease, section, body, sectionIndex, docs);
        return docs;
    }

    /**
     * 从文件名取作物名：13-山西小麦病虫害.md → 小麦。
     * 取不到就返回空串，metadata 里不带这个字段，不影响检索。
     */
    private static String cropOf(String filename) {
        if (filename == null) {
            return "";
        }
        String name = filename.replaceFirst("^\\d+-", "").replaceFirst("\\.md$", "");
        String[] crops = {"玉米", "小麦", "苹果", "梨", "马铃薯", "番茄"};
        for (String crop : crops) {
            if (name.contains(crop)) {
                return crop;
            }
        }
        return "";
    }

    private void flushSection(String filename, String crop, String disease, String section,
                              StringBuilder body, int sectionIndex, List<Document> docs) {
        if (body.length() == 0) return;
        // markdown 标题之间常有一个空行，只按 length 判断会把空行也当成正文，
        // 结果每种病害都多出一条"【病害 / 概述】"的空片段（向量库约 18% 是这种垃圾数据）。
        String bodyText = body.toString().strip();
        if (bodyText.isEmpty()) {
            body.setLength(0);
            return;
        }

        // 正文第一行重复【病害名 / 小节名】：
        // 否则向量模型只看到"农业防治：选用抗锈病品种..."，不知道这是哪种病的防治
        String text = String.format("【%s / %s】\n%s", disease, section, bodyText);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", filename);           // 出处文件，回答里能标【资料1 ｜ 13-山西小麦病虫害.md】
        metadata.put("disease", disease);            // 病害名，可按病害过滤
        metadata.put("section", section);            // 小节名：症状识别 / 防治措施 ...
        metadata.put("chunkIndex", sectionIndex);
        if (!crop.isEmpty()) {
            metadata.put("crop", crop);              // 作物名，可按作物过滤
        }

        if (text.length() <= SECTION_SPLIT_LIMIT) {
            docs.add(new Document(text, metadata));
        } else {
            // 过长的小节再按 token 切
            TokenTextSplitter splitter = TokenTextSplitter.builder()
                    .withChunkSize(400)
                    .withMinChunkSizeChars(200)
                    .withKeepSeparator(true)
                    .build();
            docs.addAll(splitter.apply(List.of(new Document(text, metadata))));
        }
        body.setLength(0);
    }

    // ==================== 给"检索演示 / 对比实验"接口用 ====================

    /**
     * 只检索、不生成。返回命中的片段、相似度与出处，用来证明
     * "答案不是模型编的，是从库里捞出来的"。
     */
    public List<Map<String, Object>> search(String query, Integer topK) {
        List<Document> docs = documentRetriever.retrieve(query, topK == null ? 0 : topK);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Document doc : docs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("content", doc.getText());
            item.put("score", doc.getScore());
            item.putAll(doc.getMetadata());
            result.add(item);
        }
        return result;
    }
}
