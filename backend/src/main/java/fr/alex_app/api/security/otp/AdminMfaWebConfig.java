package fr.alex_app.api.security.otp;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The second factor guards every administration route. */
@Configuration(proxyBeanMethods = false)
class AdminMfaWebConfig implements WebMvcConfigurer {

    private final AdminMfaInterceptor interceptor;

    AdminMfaWebConfig(AdminMfaInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/admin/**");
    }
}
