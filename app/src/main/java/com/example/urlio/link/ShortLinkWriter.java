package com.example.urlio.link;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** 단축 링크 생성 시도를 독립된 트랜잭션 경계로 저장합니다. */
@Component
public class ShortLinkWriter {

    private final ShortLinkRepository repository;

    ShortLinkWriter(ShortLinkRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<ShortLink> saveIfCodeAvailable(ShortLink link) {
        if (repository.existsByCodeAndStatus(link.getCode(), LinkStatus.ACTIVE)) {
            return Optional.empty();
        }

        return Optional.of(repository.saveAndFlush(link));
    }
}
