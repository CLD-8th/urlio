
package com.example.urlio.link;

import com.example.urlio.exception.InvalidRequestException;
import com.example.urlio.exception.NotFoundException;
import com.example.urlio.exception.UnauthorizedException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Map;

@RestController
public class LinkController {

    private final ShortLinkService shortLinkService;
    private final DynamoDbClickStatsRecorder clickStatsRecorder;
    private final LinkStatsService linkStatsService;

    public LinkController(
            ShortLinkService shortLinkService,
            DynamoDbClickStatsRecorder clickStatsRecorder,
            LinkStatsService linkStatsService
    ) {
        this.shortLinkService = shortLinkService;
        this.clickStatsRecorder = clickStatsRecorder;
        this.linkStatsService = linkStatsService;
    }

    private Long currentUserId() {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof Long userId)) {
            throw new UnauthorizedException("로그인이 필요합니다.");
        }

        return userId;
    }

    @PostMapping("/api/links")
    public ResponseEntity<LinkResponse> create(
            @RequestBody CreateLinkRequest request
    ) {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        ShortLink link;

        if (authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof Long userId) {

            // 로그인 회원: 사용자 ID 연결
            link = shortLinkService.createMemberLink(request.url(),userId);
        } else {
            // 비회원: 게스트 링크 생성
            link = shortLinkService.createGuestLink(request.url());
        }

        String shortUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/{code}")
                .buildAndExpand(link.getCode())
                .toUriString();

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new LinkResponse(
                        link.getCode(),
                        shortUrl,
                        link.getOriginalUrl(),
                        link.getCreatedAt(),
                        link.getExpiresAt(),
                        link.getStatus().name()
                ));
    }

    @GetMapping("/api/users/me/links")
    public ResponseEntity<List<LinkResponse>> getMyLinks() {
        Long userId = currentUserId();

        List<LinkResponse> links = shortLinkService.findMemberLinks(userId)
                .stream()
                .map(link -> {
                    String shortUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
                            .path("/{code}")
                            .buildAndExpand(link.getCode())
                            .toUriString();

                    return new LinkResponse(
                            link.getCode(),
                            shortUrl,
                            link.getOriginalUrl(),
                            link.getCreatedAt(),
                            link.getExpiresAt(),
                            link.getStatus().name()
                    );
                })
                .toList();

        return ResponseEntity.ok(links);
    }

    // FR-3: 회원 링크별 클릭 통계 조회
    @GetMapping("/api/users/me/links/stats")
    public ResponseEntity<LinkStatsResponse> getMyLinkStats(
            @RequestParam(defaultValue = "7") int days
    ) {
        Long userId = currentUserId();

        if (days < 1 || days > 90) {
            throw new InvalidRequestException(
                    "조회 기간은 1일부터 90일까지 입력할 수 있습니다."
            );
        }

        List<LinkStatsService.LinkStats> links =
                linkStatsService.getMemberLinkStats(userId, days);

        return ResponseEntity.ok(new LinkStatsResponse(days, links));
    }

    // FR-5: 회원 링크 삭제
    @DeleteMapping("/api/links/{code:[A-Za-z0-9]{7}}")
    public ResponseEntity<Void> deleteMemberLink(
            @PathVariable String code
    ) {
        Long userId = currentUserId();

        shortLinkService.deleteMemberLink(code, userId);

        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{code:[A-Za-z0-9]{7}}")
    public ResponseEntity<Void> redirect(@PathVariable String code) {
        Optional<LinkDestination> link = shortLinkService.findActiveLink(code);

        if (link.isEmpty()) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create("/not-found"))
                    .cacheControl(CacheControl.noStore())
                    .build();
        }

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create("/confirm-link?code=" + code))
                .cacheControl(CacheControl.noStore())
                .build();
    }

    // 확인 페이지에서 이동할 원본 URL 조회
    @GetMapping("/api/links/{code:[A-Za-z0-9]{7}}/destination")
    public ResponseEntity<Map<String, String>> getDestination(
            @PathVariable String code
    ) {
        Optional<LinkDestination> link = shortLinkService.findActiveLink(code);

        if (link.isEmpty()) {
            throw new NotFoundException("링크를 찾을 수 없습니다.");
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("url", link.get().originalUrl()));
    }

    // 사용자가 실제로 이동하기를 눌렀을 때 클릭 기록
    @PostMapping("/api/links/{code:[A-Za-z0-9]{7}}/click")
    public ResponseEntity<Map<String, String>> recordConfirmedClick(
            @PathVariable String code
    ) {
        Optional<LinkDestination> link = shortLinkService.findActiveLink(code);

        if (link.isEmpty()) {
            throw new NotFoundException("링크를 찾을 수 없습니다.");
        }

        clickStatsRecorder.recordClick(link.get().id());

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("url", link.get().originalUrl()));
    }

    public record CreateLinkRequest(String url) {
    }

    public record LinkResponse(
            String code,
            String shortUrl,
            String originalUrl,
            Instant createdAt,
            Instant expiresAt,
            String status
    ) {
    }

    public record LinkStatsResponse(
            int days,
            List<LinkStatsService.LinkStats> links
    ) {
    }
}
