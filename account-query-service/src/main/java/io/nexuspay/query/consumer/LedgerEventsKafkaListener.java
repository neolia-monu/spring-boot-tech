package io.nexuspay.query.consumer;

import io.nexuspay.common.api.CorrelationHeaders;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class LedgerEventsKafkaListener {

    private final AccountProjectionService projectionService;

    public LedgerEventsKafkaListener(AccountProjectionService projectionService) {
        this.projectionService = projectionService;
    }

    @KafkaListener(
            topics = "${nexuspay.account-query.topics.events:ledger.events.v1}",
            groupId = "${spring.kafka.consumer.group-id:account-query-service}"
    )
    public void onMessage(ConsumerRecord<String, String> record) {
        String correlationId = CorrelationHeaders.resolveOrGenerate(headerValue(record, CorrelationHeaders.CORRELATION_ID));
        String traceParent = headerValue(record, CorrelationHeaders.TRACEPARENT);

        MDC.put("correlationId", correlationId);
        if (traceParent != null) {
            MDC.put("traceparent", traceParent);
        }
        try {
            projectionService.handleEvent(record.key(), record.value(), correlationId, traceParent);
        } finally {
            MDC.remove("correlationId");
            MDC.remove("traceparent");
        }
    }

    private String headerValue(ConsumerRecord<String, String> record, String headerName) {
        Header header = record.headers().lastHeader(headerName);
        if (header == null || header.value() == null) {
            return null;
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
