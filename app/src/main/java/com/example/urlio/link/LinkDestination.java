package com.example.urlio.link;

import java.time.Instant;

/** 단축 링크 리다이렉트에 필요한 최소 불변 페이로드입니다. */
public record LinkDestination(Long id, String code, String originalUrl, Instant expiresAt) {

    static LinkDestination from(ShortLink link) {
        return new LinkDestination(link.getId(), link.getCode(), link.getOriginalUrl(), link.getExpiresAt());
    }
}
