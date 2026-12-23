package com.example.urlio.link;

import com.example.urlio.exception.ForbiddenException;
import com.example.urlio.exception.NotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShortLinkServiceTest {

    private final Instant now = Instant.parse("2026-12-01T00:00:00Z");
    private final String code = "Abc1234";
    private final String url = "https://example.com/article";

    private final ShortLinkRepository repository = mock(ShortLinkRepository.class);
    private final ShortLinkCache cache = mock(ShortLinkCache.class);

    private final ShortLinkService service =
            new ShortLinkService(repository, cache, Clock.fixed(now, ZoneOffset.UTC), List.of("urlio.example.com"));

    @Test
    void 캐시_미스_시_활성_링크의_원본_URL을_DB에서_조회하고_캐시에_저장한다() {
        ShortLink link = new ShortLink(
                code,
                url,
                now.minusSeconds(60),
                now.plusSeconds(60)
        );

        when(cache.get(code)).thenReturn(Optional.empty());
        when(repository.findByCodeAndStatus(code, LinkStatus.ACTIVE))
                .thenReturn(Optional.of(link));

        LinkDestination destination = service.findActiveLink(code).orElseThrow();

        assertEquals(url, destination.originalUrl());
        verify(cache).put(destination);
    }

    @Test
    void 만료_시각과_동일한_시점에_링크는_만료_처리된다() {
        ShortLink link = new ShortLink(
                code,
                url,
                now.minusSeconds(60),
                now
        );

        when(cache.get(code)).thenReturn(Optional.empty());
        when(repository.findByCodeAndStatus(code, LinkStatus.ACTIVE))
                .thenReturn(Optional.of(link));

        assertTrue(service.findActiveLink(code).isEmpty());
        assertEquals(LinkStatus.EXPIRED, link.getStatus());
        verify(cache).evict(code);
    }

    @Test
    void 회원은_본인의_링크를_삭제할_수_있다() {
        Long userId = 1L;

        ShortLink link = new ShortLink(
                code,
                url,
                now.minusSeconds(60),
                null,
                userId
        );

        when(repository.findByCodeAndStatus(code, LinkStatus.ACTIVE))
                .thenReturn(Optional.of(link));

        service.deleteMemberLink(code, userId);

        assertEquals(LinkStatus.DELETED, link.getStatus());
        assertEquals(now, link.getDeletedAt());

        verify(cache).evict(code);
    }

    @Test
    void 존재하지_않는_링크를_삭제하면_NotFoundException을_던진다() {
        Long userId = 1L;

        when(repository.findByCodeAndStatus(code, LinkStatus.ACTIVE))
                .thenReturn(Optional.empty());

        assertThrows(
                NotFoundException.class,
                () -> service.deleteMemberLink(code, userId)
        );

        verify(cache, never()).evict(code);
    }

    @Test
    void 다른_회원의_링크를_삭제하면_ForbiddenException을_던진다() {
        Long ownerId = 1L;
        Long requesterId = 2L;

        ShortLink link = new ShortLink(
                code,
                url,
                now.minusSeconds(60),
                null,
                ownerId
        );

        when(repository.findByCodeAndStatus(code, LinkStatus.ACTIVE))
                .thenReturn(Optional.of(link));

        assertThrows(
                ForbiddenException.class,
                () -> service.deleteMemberLink(code, requesterId)
        );

        assertEquals(LinkStatus.ACTIVE, link.getStatus());
        assertNull(link.getDeletedAt());

        verify(cache, never()).evict(code);
    }

    @Test
    void 비회원_링크_생성_시_사전_중복_조회에서_충돌하면_재시도한다() {
        Queue<String> codes = new ArrayDeque<>(List.of("Dup1234", "Fresh12"));
        ShortLinkService deterministicService = new ShortLinkService(
                repository,
                cache,
                new ShortLinkWriter(repository),
                Clock.fixed(now, ZoneOffset.UTC),
                List.of("urlio.example.com"),
                codes::remove
        );

        when(repository.existsByCodeAndStatus("Dup1234", LinkStatus.ACTIVE)).thenReturn(true);
        when(repository.existsByCodeAndStatus("Fresh12", LinkStatus.ACTIVE)).thenReturn(false);
        when(repository.saveAndFlush(any(ShortLink.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ShortLink saved = deterministicService.createGuestLink(url);

        assertEquals("Fresh12", saved.getCode());
        assertEquals(url, saved.getOriginalUrl());
        verify(repository, times(1)).saveAndFlush(any(ShortLink.class));
        verify(cache).put(argThat(destination -> "Fresh12".equals(destination.code())));
    }

    @Test
    void 비회원_링크_생성_시_저장_중_무결성_예외가_발생하면_재시도한다() {
        Queue<String> codes = new ArrayDeque<>(List.of("Race123", "Safe456"));
        ShortLinkService deterministicService = new ShortLinkService(
                repository,
                cache,
                new ShortLinkWriter(repository),
                Clock.fixed(now, ZoneOffset.UTC),
                List.of("urlio.example.com"),
                codes::remove
        );

        when(repository.existsByCodeAndStatus(anyString(), eq(LinkStatus.ACTIVE))).thenReturn(false);
        when(repository.saveAndFlush(any(ShortLink.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate active_code"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ShortLink saved = deterministicService.createGuestLink(url);

        assertEquals("Safe456", saved.getCode());
        verify(repository, times(2)).saveAndFlush(any(ShortLink.class));
        verify(cache).put(argThat(destination -> "Safe456".equals(destination.code())));
    }

    @Test
    void 회원_링크_생성_시_저장_중_무결성_예외가_발생하면_재시도한다() {
        Queue<String> codes = new ArrayDeque<>(List.of("Race123", "Safe456"));
        ShortLinkService deterministicService = new ShortLinkService(
                repository,
                cache,
                new ShortLinkWriter(repository),
                Clock.fixed(now, ZoneOffset.UTC),
                List.of("urlio.example.com"),
                codes::remove
        );

        when(repository.existsByCodeAndStatus(anyString(), eq(LinkStatus.ACTIVE))).thenReturn(false);
        when(repository.saveAndFlush(any(ShortLink.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate active_code"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ShortLink saved = deterministicService.createMemberLink(url, 7L);

        assertEquals("Safe456", saved.getCode());
        assertEquals(7L, saved.getUserId());
        assertNull(saved.getExpiresAt());
        verify(repository, times(2)).saveAndFlush(any(ShortLink.class));
        verify(cache).put(argThat(destination -> "Safe456".equals(destination.code())));
    }

    @Test
    void 비회원_링크_생성_시_모든_재시도가_충돌하면_IllegalStateException을_던진다() {
        when(repository.existsByCodeAndStatus(anyString(), eq(LinkStatus.ACTIVE))).thenReturn(false);
        when(repository.saveAndFlush(any(ShortLink.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate active_code"));

        assertThrows(IllegalStateException.class, () -> service.createGuestLink(url));

        verify(repository, times(10)).saveAndFlush(any(ShortLink.class));
        verifyNoInteractions(cache);
    }

    @Test
    void 대소문자_서브도메인_포트가_포함된_자기_도메인_URL은_생성을_거부한다() {
        List<String> selfUrls = List.of(
                "https://urlio.example.com/Abc1234",
                "HTTP://URLIO.example.com:8080/Abc1234",
                "https://app.urlio.example.com/path?x=1",
                "https://a.b.urlio.example.com:8443/",
                "https://urlio.example.com./Abc1234"
        );

        for (String selfUrl : selfUrls) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.createGuestLink(selfUrl),
                    () -> "Expected rejection for self-domain URL: " + selfUrl
            );
            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.createMemberLink(selfUrl, 1L),
                    () -> "Expected rejection for member self-domain URL: " + selfUrl
            );
        }

        verifyNoInteractions(repository, cache);
    }

    @Test
    void 설정에_추가된_사용자_정의_자기_도메인_URL은_생성을_거부한다() {
        ShortLinkService customDomainService = new ShortLinkService(
                repository,
                cache,
                Clock.fixed(now, ZoneOffset.UTC),
                List.of("https://SHORT.EXAMPLE.ORG:8443/", "localhost")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> customDomainService.createGuestLink("http://sub.short.example.org/abc")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> customDomainService.createGuestLink("http://localhost:8080/Abc1234")
        );

        verifyNoInteractions(repository, cache);
    }

    @Test
    void 유사_도메인이나_쿼리스트링에_자기_도메인이_포함된_URL은_생성을_허용한다() {
        when(repository.existsByCodeAndStatus(anyString(), eq(LinkStatus.ACTIVE))).thenReturn(false);
        when(repository.saveAndFlush(any(ShortLink.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        List<String> allowedUrls = List.of(
                "https://noturlio.example.com/path",
                "https://urlio.example.com.evil.com/path",
                "https://example.com/redirect?target=https://urlio.example.com/Abc1234"
        );

        for (String allowedUrl : allowedUrls) {
            ShortLink saved = service.createGuestLink(allowedUrl);
            assertEquals(allowedUrl, saved.getOriginalUrl());
        }
    }
}
