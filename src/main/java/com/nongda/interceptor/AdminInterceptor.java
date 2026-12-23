package com.nongda.interceptor;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.nongda.entity.User;
import com.nongda.mapper.UserMapper;
import com.nongda.util.TokenUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 管理员拦截器：只用在 /api/admin/** 上，比 LoginInterceptor 多一道 "角色" 检查。
 *
 * 这里自己再查一次 token，而不是读 LoginInterceptor 塞进 request 的 userId：
 * 拦截器执行顺序由注册顺序保证，万一以后有人调整顺序，依赖 request 属性的写法会静默失效
 * （拿到 null 直接 401），排查起来很费劲。自己按 token 查一遍，两个拦截器互不依赖。
 *
 * 401 = "你还没证明你是谁"，前端应送回登录页；
 * 403 = "证明过了，但你不配"，前端只弹提示，不要踢人。
 */
@Component
public class AdminInterceptor implements HandlerInterceptor {

    private final UserMapper userMapper;

    public AdminInterceptor(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        // 放行预检请求
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        // 1. 没登录 / token 过期：401，和 LoginInterceptor 保持同一套响应格式
        Long userId = TokenUtil.getUserId(request.getHeader("Authorization"));
        if (userId == null) {
            writeJson(response, 401, "请先登录");
            return false;
        }

        // 2. 登录了但不是管理员：403
        User user = userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getId, userId));
        if (user == null || !"admin".equals(user.getRole())) {
            writeJson(response, 403, "只有管理员才能访问后台接口");
            return false;
        }

        // 3. 把 userId 挂上，后台接口想记 "谁操作的" 可以直接取
        request.setAttribute("userId", userId);
        return true;
    }

    /** 手写 JSON，省掉 ObjectMapper；格式和 Result 保持一致 */
    private void writeJson(HttpServletResponse response, int code, String message) throws Exception {
        response.setStatus(code);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + code + ",\"message\":\"" + message + "\",\"data\":null}");
    }
}
