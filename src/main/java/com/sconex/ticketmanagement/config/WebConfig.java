package com.sconex.ticketmanagement.config;

import java.util.Map;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * The project in the URL is the authoritative context. If the client also sends X-Project-Id it must
     * match, which catches front ends operating on a stale project selection.
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                String header = request.getHeader("X-Project-Id");
                Object vars = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
                if (header != null && vars instanceof Map<?, ?> map && map.get("projectId") != null
                        && !header.trim().equals(map.get("projectId"))) {
                    throw new ApiException(ErrorCode.VALIDATION_FAILED,
                            "X-Project-Id does not match the project in the URL");
                }
                return true;
            }
        }).addPathPatterns("/api/projects/**");
    }
}
