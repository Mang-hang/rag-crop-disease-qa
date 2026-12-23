package com.nongda.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.nongda.entity.User;

public interface UserService extends IService<User> {

    /**
     * 注册：校验用户名唯一，BCrypt 加密密码后入库
     *
     * @return 新用户 id
     */
    Long register(String username, String password);

    /**
     * 登录：校验用户名密码，返回 token
     *
     * @return token 字符串，失败抛异常
     */
    String login(String username, String password);
}
