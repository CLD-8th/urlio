package com.example.urlio.link;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DynamoDbClickStatsRecorderTest {

    @Test
    void 링크_ID와_UTC_날짜를_기준으로_일별_클릭_수를_증가시킨다() {
        // 서울 시각 2026-12-02 00:30은 UTC 기준으로 12월 1일이다.
        Instant now = Instant.parse("2026-12-01T15:30:00Z");
        DynamoDbAsyncClient client = mock(DynamoDbAsyncClient.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<DynamoDbAsyncClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.updateItem(any(UpdateItemRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(UpdateItemResponse.builder().build()));

        DynamoDbClickStatsRecorder recorder =
                new DynamoDbClickStatsRecorder(provider, "click-stats-test", Clock.fixed(now, ZoneOffset.UTC));

        recorder.recordClick(42L);

        ArgumentCaptor<UpdateItemRequest> requestCaptor = ArgumentCaptor.forClass(UpdateItemRequest.class);
        verify(client).updateItem(requestCaptor.capture());
        UpdateItemRequest request = requestCaptor.getValue();

        assertEquals("click-stats-test", request.tableName());
        assertEquals("LINK#42", request.key().get("PK").s());
        assertEquals("DATE#2026-12-01", request.key().get("SK").s());
        assertEquals(
                "ADD #clicks :inc SET #linkId = :linkId, #clickDate = :clickDate, #updatedAt = :updatedAt",
                request.updateExpression());
        assertEquals("clicks", request.expressionAttributeNames().get("#clicks"));
        assertEquals("1", request.expressionAttributeValues().get(":inc").n());
        assertEquals("42", request.expressionAttributeValues().get(":linkId").n());
        assertEquals("2026-12-01", request.expressionAttributeValues().get(":clickDate").s());
        assertEquals(now.toString(), request.expressionAttributeValues().get(":updatedAt").s());
    }
}
