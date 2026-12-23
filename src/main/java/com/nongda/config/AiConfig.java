package com.nongda.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.memory.repository.jdbc.JdbcChatMemoryRepository;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 相关 Bean 的装配：ChatMemory（长期记忆）+ ChatClient（带记忆的对话客户端）。
 *
 * 为什么必须集中在这里：带记忆的 ChatClient 全项目只能有一个。
 * 如果每个 Controller 各自 builder.build()，记忆各存各的、互相看不见。
 */
@Configuration
public class AiConfig {

    /**
     * 记忆本体：窗口式记忆，只保留最近 N 条，避免上下文越滚越长、token 越烧越多。
     * JdbcChatMemoryRepository 由 starter 自动配置（读 spring.ai.chat.memory.repository.jdbc.*），
     * 数据落在 SPRING_AI_CHAT_MEMORY 表，重启后端也不会失忆。
     */
    @Bean
    public ChatMemory chatMemory(JdbcChatMemoryRepository repository) {
        return MessageWindowChatMemory.builder()
                .chatMemoryRepository(repository)
                .maxMessages(20)          // 每个会话最多记 20 条（约 10 个来回）
                .build();
    }

    /**
     * 带记忆的 ChatClient：挂上 MessageChatMemoryAdvisor 后，
     * 每次调用会自动 "取历史拼到 prompt 前面" + "把这一轮问答写回记忆"。
     */
    @Bean
    public ChatClient chatClient(ChatModel chatModel, ChatMemory chatMemory) {
        return ChatClient.builder(chatModel)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }
}
