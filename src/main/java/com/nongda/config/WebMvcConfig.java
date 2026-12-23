package com.nongda.config;

import com.nongda.interceptor.AdminInterceptor;
import com.nongda.interceptor.LoginInterceptor;
import com.nongda.interceptor.RateLimitInterceptor;
import com.nongda.service.FileStorageService;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final LoginInterceptor loginInterceptor;
    private final AdminInterceptor adminInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;
    private final FileStorageService fileStorageService;

    public WebMvcConfig(LoginInterceptor loginInterceptor, AdminInterceptor adminInterceptor,
                        RateLimitInterceptor rateLimitInterceptor, FileStorageService fileStorageService) {
        this.loginInterceptor = loginInterceptor;
        this.adminInterceptor = adminInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.fileStorageService = fileStorageService;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(loginInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        // 首页与前端路由（Vue Router 的 history 模式需要回退到 index.html）
                        "/",
                        "/login",
                        "/register",
                        // 后台页面本身不拦：它只是一个空壳，数据全靠 /api/admin/** 拿。
                        // 不写这条的话，在后台页面按 F5 会被拦截器返回一坨 401 JSON。
                        "/admin/qa",
                        "/eval",
                        // 静态资源，Vue打包后的页面资源
                        "/index.html",
                        "/assets/**",
                        "/favicon.ico",
                        "/css/**",
                        "/js/**",
                        "/img/**",
                        // 上传图片的对外访问（<img src="/files/..."> 带不了 Authorization 头，必须放行）
                        "/files/**",
                        // 健康检查
                        "/api/health",
                        // 作业三：草稿生成接口，不需要登录
                        "/api/v1/drafts/**",
                        // Swagger 接口文档
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/v3/api-docs/**",
                        // 登录注册接口
                        "/api/auth/**",
                        "/error"
                );

        // 后台接口在 "已登录" 之上再加一道 "是不是管理员"
        // /api/admin/** 先过 LoginInterceptor（有 token 吗），再过 AdminInterceptor（是 admin 吗）
        // /api/eval/** 是论文实验接口，每次都要连调大模型，同样只给管理员用
        registry.addInterceptor(adminInterceptor)
                .addPathPatterns("/api/admin/**", "/api/eval/**");

        // AI 接口按用户限流：每分钟最多 app.rate-limit.per-minute 次，超了返回 429
        registry.addInterceptor(rateLimitInterceptor)
                .addPathPatterns("/api/ai/**", "/api/eval/**");
    }

    /** 前端路由回退：/、/login、/register、/admin/qa、/eval 都交给 index.html 处理 */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/index.html");
        registry.addViewController("/login").setViewName("forward:/index.html");
        registry.addViewController("/register").setViewName("forward:/index.html");
        registry.addViewController("/admin/qa").setViewName("forward:/index.html");
        registry.addViewController("/eval").setViewName("forward:/index.html");
    }

    /**
     * 上传图片的静态映射：/files/** -> 磁盘上的 uploads 目录。
     * FileStorageService 存图时返回的相对路径（如 2026/11/05/u1_ab.jpg）
     * 拼在 /files/ 后面就是完整可访问地址。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path root = fileStorageService.getRootDir();
        // Windows 路径要带前导斜杠：file:///D:/xxx/uploads/
        String location = root.toUri().toString();
        registry.addResourceHandler("/files/**").addResourceLocations(location);
    }

    /** 跨域配置 */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }
}
