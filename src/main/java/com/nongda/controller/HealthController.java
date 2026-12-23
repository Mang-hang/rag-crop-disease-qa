package com.nongda.controller;

import com.nongda.common.Result;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查：一眼确认 数据库 / AI / 向量库 配置是否就绪。
 *
 * 挂在 /api/health，免登录（WebMvcConfig 里放行），方便部署后快速排障。
 * 数据库真发一条 SELECT 1；AI 只确认配置存在，不真调接口（避免每次探活烧额度）。
 */
@RestController
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final Environment environment;

    public HealthController(JdbcTemplate jdbcTemplate, Environment environment) {
        this.jdbcTemplate = jdbcTemplate;
        this.environment = environment;
    }

    @GetMapping("/api/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();

        // 数据库：真发一条 SELECT 1
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            data.put("db", "ok");
        } catch (Exception e) {
            data.put("db", "down: " + e.getMessage());
        }

        // AI：检查配置是否已填写
        data.put("ai", hasText(environment.getProperty("spring.ai.openai.api-key")) ? "configured" : "missing");
        data.put("vectorStore",
                hasText(environment.getProperty("spring.ai.vectorstore.type")) ? "configured" : "missing");
        data.put("uptime", human(Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime())));
        return Result.success(data);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String human(Duration d) {
        long days = d.toDays();
        long hours = d.toHoursPart();
        long minutes = d.toMinutesPart();
        if (days > 0) {
            return days + "d " + hours + "h";
        }
        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        return minutes + "m";
    }
}
