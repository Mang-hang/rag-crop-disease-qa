package com.nongda.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nongda.common.Result;
import com.nongda.util.TokenUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录拦截器：从 Authorization 头取 token，换不到 userId 就返回 401。
 * 放行的路径在 WebMvcConfig 里配置（/api/auth/**）。
 *
 * 顺带做请求耗时统计：preHandle 记开始时间，afterCompletion 打日志，
 * 方便看出 AI 调用平均多少秒、哪个接口最慢。
 */
@Component
public class LoginInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(LoginInterceptor.class);

    private static final String ATTR_START = "_startTime";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 放行预检请求
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        request.setAttribute(ATTR_START, System.currentTimeMillis());

        String token = request.getHeader("Authorization");
        Long userId = TokenUtil.getUserId(token);

        if (userId == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(objectMapper.writeValueAsString(
                    Result.error(401, "未登录或登录已过期")));
            return false;
        }

        // 把 userId 放到 request 里，后续 Controller 可取
        request.setAttribute("userId", userId);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        Object start = request.getAttribute(ATTR_START);
        if (start instanceof Long startMillis) {
            long cost = System.currentTimeMillis() - startMillis;
            // 超过 1 秒才打，避免刷屏；AI 接口天然都在这条线以上
            if (cost > 1000) {
                log.info("[慢请求] {} {} -> {}ms", request.getMethod(), request.getRequestURI(), cost);
            }
        }
    }
}
