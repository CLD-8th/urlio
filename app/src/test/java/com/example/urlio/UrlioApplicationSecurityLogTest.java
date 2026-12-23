package com.example.urlio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.userdetails.UserDetailsService;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "jwt.secret=abcdefghijklmnopqrstuvwxyz123456",
        "spring.datasource.url=jdbc:h2:mem:security-log-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none"
})
@ExtendWith(OutputCaptureExtension.class)
class UrlioApplicationSecurityLogTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void 애플리케이션_기동_시_임시_보안_비밀번호_경고_로그를_출력하지_않는다(CapturedOutput output) {
        assertThat(output.getAll()).doesNotContain("Using generated security password");
        assertThat(applicationContext.getBeansOfType(UserDetailsService.class)).isEmpty();
    }
}
