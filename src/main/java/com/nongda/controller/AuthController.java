package com.nongda.controller;

import com.nongda.common.Result;
import com.nongda.entity.User;
import com.nongda.service.UserService;
import com.nongda.util.TokenUtil;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    /**
     * 注册：接收 { username, password, confirmPassword }
     * 字段名和前端 axios.post 里的 key 保持一致
     */
    @PostMapping("/register")
    public Result<Long> register(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");
        String confirmPassword = body.get("confirmPassword");
        // 两次一致性后端也要查：绕过前端直接调接口的人不遵守表单校验
        if (confirmPassword != null && !confirmPassword.equals(password)) {
            return Result.error("两次输入的密码不一致");
        }
        try {
            Long id = userService.register(username, password);
            return Result.success(id);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage());
        }
    }

    /**
     * 登录：接收 { username, password }，返回 { token, userInfo }
     */
    @PostMapping("/login")
    public Result<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");
        try {
            String token = userService.login(username, password);

            // 查一下用户基本信息回给前端（不返回密码）
            User user = userService.lambdaQuery()
                    .eq(User::getUsername, username)
                    .one();

            Map<String, Object> userInfo = new HashMap<>();
            userInfo.put("id", user.getId());
            userInfo.put("username", user.getUsername());
            // 前端靠 role 决定顶栏是否显示「问答管理」入口（真正的权限判断在后端拦截器）
            userInfo.put("role", user.getRole());

            Map<String, Object> data = new HashMap<>();
            data.put("token", token);
            data.put("userInfo", userInfo);
            return Result.success(data);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage());
        }
    }

    /**
     * 退出登录：token 放在 Authorization 头里，从内存账本里删掉即失效。
     * 前端当前只在任务四里补上这一行调用，删完的 token 再请求任何接口都是 401。
     */
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader(value = "Authorization", required = false) String token) {
        TokenUtil.remove(token);
        return Result.success();
    }
}
