
package com.example.urlio.link;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;

@Service
public class LinkStatsService {

    private final ShortLinkService shortLinkService;
    private final ObjectProvider<DynamoDbAsyncClient> dynamoDbClientProvider;
    private final String tableName;
    private final Clock clock;

    @Autowired
    public LinkStatsService(
            ShortLinkService shortLinkService,
            ObjectProvider<DynamoDbAsyncClient> dynamoDbClientProvider,
            @Value("${urlio.click-stats.table-name}") String tableName
    ) {
        this(shortLinkService, dynamoDbClientProvider, tableName, Clock.systemUTC());
    }

    LinkStatsService(
            ShortLinkService shortLinkService,
            ObjectProvider<DynamoDbAsyncClient> dynamoDbClientProvider,
            String tableName,
            Clock clock
    ) {
        this.shortLinkService = shortLinkService;
        this.dynamoDbClientProvider = dynamoDbClientProvider;
        this.tableName = tableName;
        this.clock = clock;
    }

    public List<LinkStats> getMemberLinkStats(Long userId, int days) {
        List<ShortLink> links = shortLinkService.findMemberLinks(userId);

        LocalDate endDate = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate startDate = endDate.minusDays(days - 1L);

        DynamoDbAsyncClient client = dynamoDbClientProvider.getIfAvailable();

        List<LinkStats> result = new ArrayList<>();

        for (ShortLink link : links) {
            Map<LocalDate, Long> clickCounts = client == null
                    ? Map.of()
                    : queryDailyClicks(client, link.getId(), startDate, endDate);

            List<DailyClicks> dailyClicks = new ArrayList<>();
            long totalClicks = 0;

            for (LocalDate date = startDate;
                 !date.isAfter(endDate);
                 date = date.plusDays(1)) {

                long clicks = clickCounts.getOrDefault(date, 0L);

                dailyClicks.add(new DailyClicks(date.toString(), clicks));
                totalClicks += clicks;
            }

            result.add(new LinkStats(
                    link.getCode(),
                    link.getOriginalUrl(),
                    totalClicks,
                    dailyClicks
            ));
        }

        return result;
    }

    private Map<LocalDate, Long> queryDailyClicks(
            DynamoDbAsyncClient client,
            Long linkId,
            LocalDate startDate,
            LocalDate endDate
    ) {
        Map<LocalDate, Long> result = new HashMap<>();

        Map<String, AttributeValue> values = Map.of(
                ":pk", AttributeValue.builder().s("LINK#" + linkId).build(),
                ":start", AttributeValue.builder()
                        .s("DATE#" + startDate)
                        .build(),
                ":end", AttributeValue.builder()
                        .s("DATE#" + endDate)
                        .build()
        );

        Map<String, String> names = Map.of(
                "#pk", "PK",
                "#sk", "SK",
                "#clicks", "clicks"
        );

        Map<String, AttributeValue> lastEvaluatedKey = Map.of();

        do {
            QueryRequest.Builder requestBuilder = QueryRequest.builder()
                    .tableName(tableName)
                    .keyConditionExpression(
                            "#pk = :pk AND #sk BETWEEN :start AND :end"
                    )
                    .expressionAttributeNames(names)
                    .expressionAttributeValues(values)
                    .projectionExpression("#sk, #clicks");

            if (!lastEvaluatedKey.isEmpty()) {
                requestBuilder.exclusiveStartKey(lastEvaluatedKey);
            }

            QueryResponse response = client.query(requestBuilder.build()).join();

            for (Map<String, AttributeValue> item : response.items()) {
                AttributeValue sortKey = item.get("SK");
                AttributeValue clicksValue = item.get("clicks");

                if (sortKey == null || sortKey.s() == null) {
                    continue;
                }

                LocalDate date = LocalDate.parse(
                        sortKey.s().substring("DATE#".length())
                );

                long clicks = clicksValue == null || clicksValue.n() == null
                        ? 0L
                        : Long.parseLong(clicksValue.n());

                result.put(date, clicks);
            }

            lastEvaluatedKey = response.lastEvaluatedKey();

        } while (lastEvaluatedKey != null && !lastEvaluatedKey.isEmpty());

        return result;
    }

    public record LinkStats(
            String code,
            String originalUrl,
            long totalClicks,
            List<DailyClicks> dailyClicks
    ) {
    }

    public record DailyClicks(
            String date,
            long clicks
    ) {
    }
}
