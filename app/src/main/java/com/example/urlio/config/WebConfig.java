package com.example.urlio.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 주소에서 .html 을 뺀 경로 → static 의 html 파일로 연결 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/login").setViewName("forward:/login.html");
        registry.addViewController("/signup").setViewName("forward:/signup.html");
        registry.addViewController("/mypage").setViewName("forward:/mypage.html");
        registry.addViewController("/not-found").setViewName("forward:/not-found.html");
        // 7글자 영문·숫자 경로는 나중에 단축 코드(/{code})와 겹치므로 confirm 대신 confirm-link
        registry.addViewController("/confirm-link").setViewName("forward:/confirm.html");
    }
}