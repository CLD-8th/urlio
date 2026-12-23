package com.example.urlio.link;

import com.example.urlio.exception.ForbiddenException;
import com.example.urlio.exception.NotFoundException;
import com.example.urlio.exception.UnauthorizedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.IDN;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

@Service
public class ShortLinkService {

    private static final Logger log = LoggerFactory.getLogger(ShortLinkService.class);
    private static final String ALPHABET =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int CODE_LENGTH = 7;
    private static final int MAX_CODE_ATTEMPTS = 10;
    private static final Duration GUEST_LINK_TTL = Duration.ofDays(7);
    private static final List<String> DEFAULT_SELF_DOMAINS = List.of("urlio.<base_domain>");

    private final ShortLinkRepository repository;
    private final ShortLinkCache cache;
    private final ShortLinkWriter writer;
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    private final List<String> selfDomains;
    private final Supplier<String> codeGenerator;

    @Autowired
    public ShortLinkService(
            ShortLinkRepository repository,
            ShortLinkCache cache,
            ShortLinkWriter writer,
            @Value("${urlio.self-domains}") List<String> selfDomains
    ) {
        this(repository, cache, writer, Clock.systemUTC(), selfDomains, null);
    }

    public ShortLinkService(ShortLinkRepository repository, ShortLinkCache cache) {
        this(repository, cache, Clock.systemUTC());
    }

    ShortLinkService(ShortLinkRepository repository, ShortLinkCache cache, Clock clock) {
        this(repository, cache, new ShortLinkWriter(repository), clock, DEFAULT_SELF_DOMAINS, null);
    }

    ShortLinkService(
            ShortLinkRepository repository,
            ShortLinkCache cache,
            Clock clock,
            List<String> selfDomains
    ) {
        this(repository, cache, new ShortLinkWriter(repository), clock, selfDomains, null);
    }

    ShortLinkService(
            ShortLinkRepository repository,
            ShortLinkCache cache,
            ShortLinkWriter writer,
            Clock clock,
            List<String> selfDomains,
            Supplier<String> codeGenerator
    ) {
        this.repository = repository;
        this.cache = cache;
        this.writer = writer;
        this.clock = clock;
        this.selfDomains = normalizeDomains(selfDomains);
        this.codeGenerator = codeGenerator != null ? codeGenerator : this::newCode;
    }

    public ShortLink createGuestLink(String rawUrl) {
        return createShortLink(rawUrl, null, clock.instant().plus(GUEST_LINK_TTL));
    }

    public ShortLink createMemberLink(String rawUrl, Long userId) {
        return createShortLink(rawUrl, userId, null);
    }

    private ShortLink createShortLink(String rawUrl, Long userId, Instant expiresAt) {
        String originalUrl = validateAndNormalize(rawUrl);
        Instant now = clock.instant();

        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String code = codeGenerator.get();
            ShortLink candidate = new ShortLink(code, originalUrl, now, expiresAt, userId);

            try {
                // 각 시도를 별도 REQUIRES_NEW 트랜잭션에서 커밋·롤백해
                // 유니크 제약 위반이 다음 재시도의 Hibernate 세션을 오염시키지 않도록 합니다.
                Optional<ShortLink> saved = writer.saveIfCodeAvailable(candidate);
                if (saved.isPresent()) {
                    cacheAfterCommit(saved.get());
                    return saved.get();
                }
            } catch (DataIntegrityViolationException exception) {
                log.warn("Short code collision on attempt {}/{} for code {}; retrying",
                        attempt + 1, MAX_CODE_ATTEMPTS, code);
            }
        }

        throw new IllegalStateException(
                "단축 코드를 만들지 못했습니다. 잠시 후 다시 시도해 주세요."
        );
    }

    @Transactional(readOnly = true)
    public List<ShortLink> findMemberLinks(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("회원 정보가 필요합니다.");
        }

        return repository.findAllByUserIdAndStatusOrderByCreatedAtDesc(
                userId,
                LinkStatus.ACTIVE
        );
    }
    @Transactional
    public int expireGuestLinks() {
        Instant now = clock.instant();
        int expiredCount = 0;

        for (String code : repository.findExpiredGuestCodes(LinkStatus.ACTIVE, now)) {
            int updated = repository.expireGuestLink(
                    code, LinkStatus.ACTIVE, LinkStatus.EXPIRED, now);
            if (updated > 0) {
                evictAfterCommit(code);
                expiredCount += updated;
            }
        }

        return expiredCount;
    }


    // FR-5: 회원 본인의 링크 삭제
    @Transactional
    public void deleteMemberLink(String code, Long userId) {

        if (userId == null) {
            throw new UnauthorizedException("로그인이 필요합니다.");
        }

        ShortLink link = repository.findByCodeAndStatus(
                        code,
                        LinkStatus.ACTIVE
                )
                .orElseThrow(() ->
                        new NotFoundException("링크를 찾을 수 없습니다.")
                );

        if (!Objects.equals(link.getUserId(), userId)) {
            throw new ForbiddenException("본인이 생성한 링크만 삭제할 수 있습니다.");
        }

        link.markDeleted(clock.instant());

        evictAfterCommit(code);
    }

    @Transactional
    public Optional<LinkDestination> findActiveLink(String code) {
        Optional<LinkDestination> cached = cache.get(code);

        if (cached.isPresent()) {
            return cached;
        }

        Optional<ShortLink> found = repository.findByCodeAndStatus(
                code,
                LinkStatus.ACTIVE
        );

        if (found.isEmpty()) {
            return Optional.empty();
        }

        ShortLink link = found.get();

        if (link.getExpiresAt() != null
                && !link.getExpiresAt().isAfter(clock.instant())) {

            link.markExpired();
            evictAfterCommit(code);
            return Optional.empty();
        }

        LinkDestination destination = LinkDestination.from(link);
        cache.put(destination);

        return Optional.of(destination);
    }

    private void cacheAfterCommit(ShortLink link) {
        LinkDestination destination = LinkDestination.from(link);

        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cache.put(destination);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        cache.put(destination);
                    }
                }
        );
    }

    private void evictAfterCommit(String code) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cache.evict(code);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        cache.evict(code);
                    }
                }
        );
    }

    private String newCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);

        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }

        return code.toString();
    }

    private String validateAndNormalize(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank() || rawUrl.length() > 2048) {
            throw new IllegalArgumentException("URL을 입력해 주세요. (최대 2048자)");
        }

        final URI uri;
        try {
            uri = URI.create(rawUrl.trim()).normalize();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("유효한 URL을 입력해 주세요.");
        }

        String scheme = uri.getScheme();
        String host = uri.getHost();

        if (scheme == null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || host == null
                || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("http 또는 https 주소를 입력해 주세요.");
        }

        if (isSelfDomain(host)) {
            throw new IllegalArgumentException("자체 도메인 주소는 단축할 수 없습니다.");
        }

        return uri.toASCIIString();
    }

    private boolean isSelfDomain(String host) {
        String normalizedHost = normalizeDomain(host);
        if (normalizedHost.isEmpty()) {
            return false;
        }

        for (String selfDomain : selfDomains) {
            if (normalizedHost.equals(selfDomain)
                    || normalizedHost.endsWith("." + selfDomain)) {
                return true;
            }
        }

        return false;
    }

    private static List<String> normalizeDomains(List<String> domains) {
        if (domains == null || domains.isEmpty()) {
            return List.of();
        }

        return domains.stream()
                .filter(Objects::nonNull)
                .flatMap(entry -> Arrays.stream(entry.split(",")))
                .map(ShortLinkService::normalizeDomain)
                .filter(domain -> !domain.isEmpty())
                .distinct()
                .toList();
    }

    private static String normalizeDomain(String rawDomain) {
        String trimmed = rawDomain.trim();
        if (trimmed.isEmpty()) {
            return "";
        }

        String hostCandidate = trimmed;
        if (trimmed.contains("://")) {
            try {
                String parsedHost = URI.create(trimmed).getHost();
                if (parsedHost != null) {
                    hostCandidate = parsedHost;
                }
            } catch (IllegalArgumentException ignored) {
                // Fall back to direct string normalization when config value is not a full URI.
            }
        } else {
            int slashIndex = hostCandidate.indexOf('/');
            if (slashIndex >= 0) {
                hostCandidate = hostCandidate.substring(0, slashIndex);
            }
            int colonIndex = hostCandidate.indexOf(':');
            if (colonIndex >= 0 && !hostCandidate.startsWith("[")) {
                hostCandidate = hostCandidate.substring(0, colonIndex);
            }
        }

        while (hostCandidate.endsWith(".")) {
            hostCandidate = hostCandidate.substring(0, hostCandidate.length() - 1);
        }

        if (hostCandidate.isEmpty()) {
            return "";
        }

        if (hostCandidate.startsWith("[") && hostCandidate.endsWith("]")) {
            return hostCandidate.toLowerCase(Locale.ROOT);
        }

        try {
            return IDN.toASCII(hostCandidate).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ignored) {
            return hostCandidate.toLowerCase(Locale.ROOT);
        }
    }
}
