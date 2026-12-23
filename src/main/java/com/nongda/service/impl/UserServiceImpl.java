package com.nongda.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.nongda.entity.User;
import com.nongda.mapper.UserMapper;
import com.nongda.service.UserService;
import com.nongda.util.TokenUtil;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** 密码强度：6~20 位，且必须同时含字母和数字 */
    private static final java.util.regex.Pattern PASSWORD_RULE =
            java.util.regex.Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d)\\S{6,20}$");

    @Override
    public Long register(String username, String password) {
        // 用户名长度
        if (username == null || username.length() < 3 || username.length() > 20) {
            throw new RuntimeException("用户名长度要在 3~20 位之间");
        }
        // 密码强度：服务端再拦一次，前端校验只是体验，不能当安全边界
        if (password == null || !PASSWORD_RULE.matcher(password).matches()) {
            throw new RuntimeException("密码需 6~20 位，且必须同时包含字母和数字");
        }
        // 用户名唯一校验
        Long count = baseMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (count > 0) {
            throw new RuntimeException("用户名已被占用");
        }

        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(password));
        // 注册出来的一律是普通用户；管理员由开发手工 UPDATE 提权
        user.setRole("user");
        baseMapper.insert(user);
        return user.getId();
    }

    @Override
    public String login(String username, String password) {
        User user = baseMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (user == null) {
            throw new RuntimeException("用户名或密码错误");
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new RuntimeException("用户名或密码错误");
        }
        return TokenUtil.create(user.getId());
    }
}
