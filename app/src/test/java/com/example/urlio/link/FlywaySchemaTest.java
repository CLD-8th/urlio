package com.example.urlio.link;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "jwt.secret=abcdefghijklmnopqrstuvwxyz123456",
        "spring.datasource.url=jdbc:h2:mem:flyway-v3-check;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration/common,classpath:db/migration/h2",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class FlywaySchemaTest {

    @Autowired
    private ShortLinkRepository repository;

    @MockitoBean
    private ShortLinkCache cache;

    @Test
    void V3_마이그레이션은_삭제된_단축_코드의_재사용을_허용하고_활성_중복_코드는_차단한다() {
        Instant now = Instant.now();
        String code = "Reuse01";

        ShortLink first = new ShortLink(code, "https://example.com/first", now, null, 1L);
        first.markDeleted(now.plusSeconds(10));
        repository.saveAndFlush(first);

        ShortLink active = new ShortLink(code, "https://example.com/second", now.plusSeconds(20), null, 1L);
        repository.saveAndFlush(active);

        assertEquals(LinkStatus.ACTIVE, repository.findByCodeAndStatus(code, LinkStatus.ACTIVE).orElseThrow().getStatus());

        ShortLink duplicateActive = new ShortLink(
                code,
                "https://example.com/duplicate",
                now.plusSeconds(30),
                now.plus(7, ChronoUnit.DAYS)
        );
        assertThrows(DataIntegrityViolationException.class, () -> repository.saveAndFlush(duplicateActive));
    }
}
