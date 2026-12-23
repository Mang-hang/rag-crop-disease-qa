package com.nongda.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.generation.augmentation.ContextualQueryAugmenter;
import org.springframework.ai.rag.preretrieval.query.expansion.MultiQueryExpander;
import org.springframework.ai.rag.preretrieval.query.transformation.CompressionQueryTransformer;
import org.springframework.ai.rag.retrieval.join.ConcatenationDocumentJoiner;
import com.nongda.service.DiseaseDocumentRetriever;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * RAG（检索增强生成）的装配类，只干一件事：造一个"检索 + 拼上下文"的 Advisor。
 *
 * 只在 milvus profile 下生效；默认 profile 下这个 Bean 不创建，
 * AiController 里用 ObjectProvider 拿不到 advisor 就不给玉米场景挂它。
 */
@Configuration
@ConditionalOnProperty(name = "spring.ai.vectorstore.type", havingValue = "milvus")
public class RagConfig {

    @Bean
    public RetrievalAugmentationAdvisor retrievalAugmentationAdvisor(
            DiseaseDocumentRetriever retriever,
            ChatModel chatModel,
            @Value("${app.rag.multi-query:true}") boolean multiQuery) {

        // ① 检索器：多取候选 → 去重 → 按病害聚簇 → 按问题意图加权
        //    检索演示、对比实验、线上问答共用同一个检索器，指标和实际效果一致

        // ② 增强器：把检索到的文档拼成带出处的文本块 + 空上下文时说什么
        ContextualQueryAugmenter augmenter = ContextualQueryAugmenter.builder()
                .allowEmptyContext(false)
                // 注意：emptyContextPromptTemplate 里不能写 {query} 之类占位符，
                // 框架渲染它时不会传任何变量，写了会抛 Not all variables were replaced
                .emptyContextPromptTemplate(new PromptTemplate(
                        "知识库里没有这方面的记录，建议咨询当地农技人员或农技站。"))
                .documentFormatter(RagConfig::formatDocuments)
                .build();

        // ③ 历史压缩改写（任务六）：把"历史 + 本轮问题"压成自包含问题，让"这个病"能指代完整
        // 关键：order(10) 把它排到记忆 Advisor 之后，才能读到历史
        RetrievalAugmentationAdvisor.Builder builder = RetrievalAugmentationAdvisor.builder()
                .documentRetriever(retriever)
                .queryAugmenter(augmenter)
                .queryTransformers(CompressionQueryTransformer.builder()
                        .chatClientBuilder(ChatClient.builder(chatModel))
                        .build())
                .order(10);

        // ④ 多查询扩展（任务六可选）：一句话问两件事时拆成多问，分别检索再合并
        if (multiQuery) {
            builder.queryExpander(MultiQueryExpander.builder()
                            .chatClientBuilder(ChatClient.builder(chatModel))
                            .numberOfQueries(3)
                            .includeOriginal(true)  // 原问题也算一条，避免改写跑偏
                            .build())
                    .documentJoiner(new ConcatenationDocumentJoiner());
        }

        return builder.build();
    }

    /**
     * 把检索结果拼成带出处的文本块：
     *   【资料1 ｜ 03-玉米南方锈病.md ｜症状识别】
     *   叶片正面散生金黄色至橙黄色夏孢子堆 ……
     *
     * 模型看到带出处的上下文，才能在回答里标【资料1】【资料2】。
     */
    private static String formatDocuments(List<Document> documents) {
        StringBuilder sb = new StringBuilder();
        int index = 1;
        for (Document doc : documents) {
            Object source = doc.getMetadata().get("source");
            Object section = doc.getMetadata().get("section");
            sb.append("【资料").append(index++);
            if (source != null) {
                sb.append(" ｜ ").append(source);
            }
            if (section != null) {
                sb.append(" ｜ ").append(section);
            }
            sb.append("】\n").append(doc.getText()).append("\n\n");
        }
        return sb.toString();
    }
}
