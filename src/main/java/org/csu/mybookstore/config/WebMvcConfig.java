package org.csu.mybookstore.config;

import org.csu.mybookstore.interceptor.AdminInterceptor;
import org.csu.mybookstore.interceptor.LoginInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final LoginInterceptor loginInterceptor;

    private final AdminInterceptor adminInterceptor;

    public WebMvcConfig(LoginInterceptor loginInterceptor, AdminInterceptor adminInterceptor) {
        this.loginInterceptor = loginInterceptor;
        this.adminInterceptor = adminInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(loginInterceptor)
                .addPathPatterns("/cart", "/checkout", "/orders", "/orders/**", "/profile", "/password");
        // 后台与前台路径互不重叠：普通页面走 LoginInterceptor，后台走 AdminInterceptor，
        // 两个拦截器不会同时对一个请求起作用，也就不会重复往 /login 跳
        registry.addInterceptor(adminInterceptor)
                .addPathPatterns("/admin", "/admin/**");
    }
}