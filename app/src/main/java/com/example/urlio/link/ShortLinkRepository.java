package com.example.urlio.link;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

import java.util.List;
import java.util.Optional;

public interface ShortLinkRepository extends JpaRepository<ShortLink, Long> {

    boolean existsByCodeAndStatus(String code, LinkStatus status);

    Optional<ShortLink> findByCode(String code);

    Optional<ShortLink> findByCodeAndStatus(String code, LinkStatus status);

    List<ShortLink> findAllByUserIdAndStatusOrderByCreatedAtDesc(
            Long userId,
            LinkStatus status
    );

    @Query("""
            select link.code from ShortLink link
            where link.userId is null and link.status = :active
              and link.expiresAt <= :now
            order by link.code
            """)
    List<String> findExpiredGuestCodes(
            @Param("active") LinkStatus active, @Param("now") Instant now);

    @Modifying
    @Query("""
            update ShortLink link set link.status = :expired
            where link.code = :code and link.userId is null
              and link.status = :active and link.expiresAt <= :now
            """)
    int expireGuestLink(
            @Param("code") String code,
            @Param("active") LinkStatus active,
            @Param("expired") LinkStatus expired,
            @Param("now") Instant now);
}