package com.example.urlio.link;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

/** 리다이렉트 응답이 DynamoDB를 기다리지 않도록 일별 클릭 수를 비동기로 집계합니다. */
@Component
public class DynamoDbClickStatsRecorder {

    private static final Logger log = LoggerFactory.getLogger(DynamoDbClickStatsRecorder.class);

    private final ObjectProvider<DynamoDbAsyncClient> clientProvider;
    private final String tableName;
    private final Clock clock;

    @Autowired
    public DynamoDbClickStatsRecorder(
            ObjectProvider<DynamoDbAsyncClient> clientProvider,
            @Value("${urlio.click-stats.table-name}") String tableName) {
        this(clientProvider, tableName, Clock.systemUTC());
    }

    DynamoDbClickStatsRecorder(
            ObjectProvider<DynamoDbAsyncClient> clientProvider,
            String tableName,
            Clock clock) {
        this.clientProvider = clientProvider;
        this.tableName = tableName;
        this.clock = clock;
    }

    public void recordClick(Long linkId) {
        if (linkId == null) {
            log.warn("Skipping click aggregation because the short-link ID is not available");
            return;
        }

        DynamoDbAsyncClient client = clientProvider.getIfAvailable();
        if (client == null) {
            // local 프로파일에는 AWS 클라이언트가 없으므로 리다이렉트 동작을 방해하지 않고 건너뜁니다.
            return;
        }

        Instant now = clock.instant();
        String clickDate = LocalDate.ofInstant(now, ZoneOffset.UTC).toString();
        UpdateItemRequest request = UpdateItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(
                        "PK", stringValue("LINK#" + linkId),
                        "SK", stringValue("DATE#" + clickDate)))
                .updateExpression("ADD #clicks :inc SET #linkId = :linkId, #clickDate = :clickDate, #updatedAt = :updatedAt")
                .expressionAttributeNames(Map.of(
                        "#clicks", "clicks",
                        "#linkId", "link_id",
                        "#clickDate", "click_date",
                        "#updatedAt", "updated_at"))
                .expressionAttributeValues(Map.of(
                        ":inc", numberValue(1),
                        ":linkId", numberValue(linkId),
                        ":clickDate", stringValue(clickDate),
                        ":updatedAt", stringValue(now.toString())))
                .build();

        try {
            client.updateItem(request).whenComplete((ignored, failure) -> {
                if (failure != null) {
                    log.warn("DynamoDB click aggregation failed for link {} on {}", linkId, clickDate, failure);
                }
            });
        } catch (RuntimeException exception) {
            // Click analytics is best-effort; it must not turn a valid redirect into an error.
            log.warn("Could not submit DynamoDB click aggregation for link {}", linkId, exception);
        }
    }

    private AttributeValue stringValue(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private AttributeValue numberValue(long value) {
        return AttributeValue.builder().n(Long.toString(value)).build();
    }
}
