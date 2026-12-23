package com.nongda.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nongda.common.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 接口限流：每个用户每分钟最多 N 次，超了返回 429。
 *
 * 只是防误刷/演示时被连点，固定窗口计数就够了，不引 Redis、不引限流框架。
 * 挂在 /api/ai/** 和 /api/eval/**（这两个路径每次请求都要真实调用大模型，成本最高）。
 * 计数 key 用 LoginInterceptor 放进 request 的 userId；取不到就放行（登录校验交给前面的拦截器）。
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final long WINDOW_MILLIS = 60_000L;

    private final int perMinute;
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** userId -> 当前一分钟窗口的计数 */
    private final Map<Long, Window> windows = new ConcurrentHashMap<>();

    public RateLimitInterceptor(@Value("${app.rate-limit.per-minute:20}") int perMinute) {
        this.perMinute = Math.max(1, perMinute);
    }

    /** 一个用户的一分钟窗口：start 是窗口起点，count 是本窗口已用次数 */
    private static final class Window {
        private long start;
        private int count;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        Object attr = request.getAttribute("userId");
        if (!(attr instanceof Long userId)) {
            return true;
        }

        long now = System.currentTimeMillis();
        Window window = windows.computeIfAbsent(userId, k -> new Window());
        synchronized (window) {
            if (now - window.start >= WINDOW_MILLIS) {
                window.start = now;
                window.count = 0;
            }
            if (++window.count > perMinute) {
                long waitSeconds = (WINDOW_MILLIS - (now - window.start)) / 1000 + 1;
                response.setStatus(429);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write(objectMapper.writeValueAsString(
                        Result.error(429, "请求太频繁了，请 " + waitSeconds + " 秒后再试")));
                return false;
            }
        }

        evictExpired(now);
        return true;
    }

    /** 窗口数攒多了顺手清理过期用户，避免 Map 只增不减（阈值以下不扫，几乎零开销） */
    private void evictExpired(long now) {
        if (windows.size() < 500) {
            return;
        }
        windows.entrySet().removeIf(entry -> {
            Window w = entry.getValue();
            synchronized (w) {
                return now - w.start >= WINDOW_MILLIS;
            }
        });
    }
}
