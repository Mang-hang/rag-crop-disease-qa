package com.nongda.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.nongda.common.BizException;
import com.nongda.entity.QaRecord;
import com.nongda.mapper.QaRecordMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识库（向量检索）服务。
 *
 * 只有在 milvus profile 下才会有 VectorStore Bean；用 ObjectProvider 拿，
 * 拿不到就返回 "未启用"，这样没装 Milvus 的环境依然能正常启动、正常问答。
 *
 * 数据流向：
 *   t_qa_record（历史问答） --ingest--> Milvus 集合 agri_knowledge --Attu 可视化
 *   用户提问 --search--> 向量相似度匹配 --> 结果拼成文本喂给大模型 / 直接返回
 */
@Service
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);

    /** DashScope 向量接口一次最多 10 条，分批灌库，别一口气全塞 */
    private static final int BATCH_SIZE = 10;

    private final ObjectProvider<VectorStore> vectorStoreProvider;
    private final QaRecordMapper qaRecordMapper;

    public KnowledgeService(ObjectProvider<VectorStore> vectorStoreProvider, QaRecordMapper qaRecordMapper) {
        this.vectorStoreProvider = vectorStoreProvider;
        this.qaRecordMapper = qaRecordMapper;
    }

    /** 向量库是否就绪（profile=milvus 且 Milvus 可连） */
    public boolean available() {
        return vectorStoreProvider.getIfAvailable() != null;
    }

    private VectorStore store() {
        VectorStore store = vectorStoreProvider.getIfAvailable();
        if (store == null) {
            throw new BizException("知识库未启用：请用 --spring.profiles.active=milvus 启动，并确认 Milvus 容器已运行");
        }
        return store;
    }

    /**
     * 把历史问答灌进向量库。
     * 只取成功、有回答的记录；同一条记录重复灌会得到新向量（演示够用，生产应做去重）。
     *
     * @return 实际写入条数
     */
    public int ingestFromQaRecords(int limit) {
        VectorStore store = store();

        List<QaRecord> records = qaRecordMapper.selectList(Wrappers.<QaRecord>lambdaQuery()
                .eq(QaRecord::getSuccess, true)
                .isNotNull(QaRecord::getAnswer)
                .orderByDesc(QaRecord::getId)
                .last("LIMIT " + limit));

        if (records.isEmpty()) {
            return 0;
        }

        int written = 0;
        for (int i = 0; i < records.size(); i += BATCH_SIZE) {
            List<QaRecord> chunk = records.subList(i, Math.min(i + BATCH_SIZE, records.size()));
            List<Document> docs = new ArrayList<>();
            for (QaRecord r : chunk) {
                String text = "【场景】" + safe(r.getModule())
                        + "\n【问题】" + safe(r.getQuestion())
                        + "\n【回答】" + safe(r.getAnswer());

                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("recordId", r.getId());
                meta.put("module", safe(r.getModule()));
                if (r.getCreateTime() != null) {
                    meta.put("createTime", r.getCreateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
                }
                docs.add(new Document(text, meta));
            }
            store.add(docs);
            written += docs.size();
        }

        log.info("知识库灌库完成：{} 条历史问答写入 Milvus", written);
        return written;
    }

    /** 向量相似度检索，返回 [{content, score, module, recordId}] */
    public List<Map<String, Object>> search(String query, int topK) {
        VectorStore store = store();
        int k = Math.min(Math.max(topK, 1), 10);

        List<Document> docs = store.similaritySearch(
                SearchRequest.builder().query(query).topK(k).build());

        List<Map<String, Object>> result = new ArrayList<>();
        for (Document d : docs) {
            Map<String, Object> item = new HashMap<>();
            item.put("content", d.getText());
            item.put("score", d.getScore());
            item.putAll(d.getMetadata());
            result.add(item);
        }
        return result;
    }

    /** 给 AI 工具用：把检索结果拼成一段可读文本 */
    public String searchAsText(String query, int topK) {
        if (!available()) {
            return "知识库未启用（当前未加载 milvus profile），无法检索。";
        }
        List<Map<String, Object>> rows = search(query, topK);
        if (rows.isEmpty()) {
            return "知识库里没有找到和「" + query + "」相关的内容。";
        }
        StringBuilder sb = new StringBuilder("知识库检索到 " + rows.size() + " 条相关内容：\n");
        int i = 1;
        for (Map<String, Object> row : rows) {
            sb.append(i++).append(". ").append(row.get("content")).append('\n');
        }
        return sb.toString();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
