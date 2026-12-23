package com.example.urlio.link;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class InternalLinkController {

    private final ShortLinkService shortLinkService;

    public InternalLinkController(ShortLinkService shortLinkService) {
        this.shortLinkService = shortLinkService;
    }

    @PostMapping("/internal/expire-links")
    public Map<String, Integer> expireLinks() {
        return Map.of("expiredCount", shortLinkService.expireGuestLinks());
    }
}