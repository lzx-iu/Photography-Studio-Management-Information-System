package cn.edu.hdu.photostudio.config;

import cn.edu.hdu.photostudio.interceptor.StudioInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 层配置：注册登录/角色拦截器、审计日志拦截器，映射上传目录
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final StudioInterceptor studioInterceptor;

    public WebConfig(StudioInterceptor studioInterceptor) {
        this.studioInterceptor = studioInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(studioInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns("/static/**", "/css/**", "/js/**", "/favicon.ico", "/error");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/static/**").addResourceLocations("classpath:/static/");
    }
}
