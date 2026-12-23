
package com.example.urlio.link;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LinkStatsServiceTest {

    private final ShortLinkService shortLinkService =
            mock(ShortLinkService.class);

    private final ObjectProvider<DynamoDbAsyncClient> provider =
            mock(ObjectProvider.class);

    private final DynamoDbAsyncClient dynamoDbClient =
            mock(DynamoDbAsyncClient.class);

    private final Clock clock = Clock.fixed(
            Instant.parse("2026-12-01T00:00:00Z"),
            ZoneOffset.UTC
    );

    @Test
    void 클릭이_없는_날짜를_0으로_채우고_총합을_계산한다() {
        ShortLink link = mock(ShortLink.class);

        when(link.getId()).thenReturn(42L);
        when(link.getCode()).thenReturn("abc1234");
        when(link.getOriginalUrl()).thenReturn("https://example.com");

        when(shortLinkService.findMemberLinks(1L))
                .thenReturn(List.of(link));

        when(provider.getIfAvailable()).thenReturn(dynamoDbClient);

        QueryResponse response = QueryResponse.builder()
                .items(List.of(
                        Map.of(
                                "SK", AttributeValue.builder()
                                        .s("DATE#2026-11-29").build(),
                                "clicks", AttributeValue.builder()
                                        .n("2").build()
                        ),
                        Map.of(
                                "SK", AttributeValue.builder()
                                        .s("DATE#2026-12-01").build(),
                                "clicks", AttributeValue.builder()
                                        .n("3").build()
                        )
                ))
                .build();

        when(dynamoDbClient.query(any(QueryRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(response));

        LinkStatsService service = new LinkStatsService(
                shortLinkService,
                provider,
                "urlio-click-stats",
                clock
        );

        List<LinkStatsService.LinkStats> result =
                service.getMemberLinkStats(1L, 3);

        assertEquals(1, result.size());

        LinkStatsService.LinkStats stats = result.get(0);

        assertEquals("abc1234", stats.code());
        assertEquals(5L, stats.totalClicks());

        assertEquals(3, stats.dailyClicks().size());

        assertEquals("2026-11-29", stats.dailyClicks().get(0).date());
        assertEquals(2L, stats.dailyClicks().get(0).clicks());

        assertEquals("2026-11-30", stats.dailyClicks().get(1).date());
        assertEquals(0L, stats.dailyClicks().get(1).clicks());

        assertEquals("2026-12-01", stats.dailyClicks().get(2).date());
        assertEquals(3L, stats.dailyClicks().get(2).clicks());
    }

    @Test
    void DynamoDB_클라이언트가_없으면_모든_날짜를_0으로_반환한다() {
        ShortLink link = mock(ShortLink.class);

        when(link.getId()).thenReturn(42L);
        when(link.getCode()).thenReturn("abc1234");
        when(link.getOriginalUrl()).thenReturn("https://example.com");

        when(shortLinkService.findMemberLinks(1L))
                .thenReturn(List.of(link));

        when(provider.getIfAvailable()).thenReturn(null);

        LinkStatsService service = new LinkStatsService(
                shortLinkService,
                provider,
                "urlio-click-stats",
                clock
        );

        List<LinkStatsService.LinkStats> result =
                service.getMemberLinkStats(1L, 3);

        assertEquals(1, result.size());
        assertEquals(0L, result.get(0).totalClicks());

        assertEquals(
                List.of(0L, 0L, 0L),
                result.get(0).dailyClicks()
                        .stream()
                        .map(LinkStatsService.DailyClicks::clicks)
                        .toList()
        );

        verifyNoInteractions(dynamoDbClient);
    }

    @Test
    void 회원의_링크가_없으면_빈_목록을_반환한다() {
        when(shortLinkService.findMemberLinks(1L))
                .thenReturn(List.of());

        LinkStatsService service = new LinkStatsService(
                shortLinkService,
                provider,
                "urlio-click-stats",
                clock
        );

        List<LinkStatsService.LinkStats> result =
                service.getMemberLinkStats(1L, 7);

        assertTrue(result.isEmpty());

    }
}
