package com.nongda.util;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 简易 Token 工具：内存里维护 token -> 登录态 的映射。
 *
 * 带过期 + 滑动续期：
 *   - 有效期 7 天（TOKEN_TTL_MILLIS）
 *   - 每次校验通过就把过期时间往后顺延，只要用户持续活跃就不会被踢下线
 *   - put 时顺手清理过期 token，避免 Map 无限膨胀
 *
 * 演示够用；生产环境多实例部署应换成 Redis 或 JWT。
 */
public final class TokenUtil {

    /** token 有效期：7 天 */
    private static final long TOKEN_TTL_MILLIS = 7L * 24 * 60 * 60 * 1000;

    /** token -> 登录态（userId + 过期时间） */
    private static final Map<String, Session> TOKEN_STORE = new ConcurrentHashMap<>();

    private record Session(Long userId, long expireAt) {
        boolean alive() {
            return System.currentTimeMillis() < expireAt;
        }

        Session refreshed() {
            return new Session(userId, System.currentTimeMillis() + TOKEN_TTL_MILLIS);
        }
    }

    private TokenUtil() {
    }

    /** 生成 token 并记录 userId */
    public static String create(Long userId) {
        evictExpired();
        String token = java.util.UUID.randomUUID().toString().replace("-", "");
        TOKEN_STORE.put(token, new Session(userId, System.currentTimeMillis() + TOKEN_TTL_MILLIS));
        return token;
    }

    /**
     * 根据 token 取 userId，取不到（不存在/已过期）返回 null。
     * 校验通过时顺延过期时间 —— 这就是 "滑动续期"。
     */
    public static Long getUserId(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        Session session = TOKEN_STORE.get(token);
        if (session == null) {
            return null;
        }
        if (!session.alive()) {
            // 过期了，顺手删掉
            TOKEN_STORE.remove(token);
            return null;
        }
        TOKEN_STORE.put(token, session.refreshed());
        return session.userId;
    }

    /** 登出时移除 token */
    public static void remove(String token) {
        if (token != null) {
            TOKEN_STORE.remove(token);
        }
    }

    /** 清理全部过期 token（put 时调用，代价低） */
    private static void evictExpired() {
        long now = System.currentTimeMillis();
        TOKEN_STORE.entrySet().removeIf(e -> e.getValue().expireAt < now);
    }
}
