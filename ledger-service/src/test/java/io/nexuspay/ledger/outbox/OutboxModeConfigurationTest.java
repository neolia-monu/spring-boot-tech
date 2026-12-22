package io.nexuspay.ledger.outbox;

import io.nexuspay.common.event.OutboxEvent;
import io.nexuspay.common.event.Topics;
import io.nexuspay.ledger.api.dto.CreateAccountRequest;
import io.nexuspay.ledger.domain.AccountEntity;
import io.nexuspay.ledger.domain.OutboxEventEntity;
import io.nexuspay.ledger.repository.AccountRepository;
import io.nexuspay.ledger.repository.IdempotencyKeyRepository;
import io.nexuspay.ledger.repository.LedgerEntryRepository;
import io.nexuspay.ledger.repository.OutboxEventRepository;
import io.nexuspay.ledger.repository.TransferRepository;
import io.nexuspay.ledger.service.LedgerService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxModeConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    OutboxTestDependencies.class,
                    OutboxRelayPublisher.class,
                    OutboxModeHealthIndicator.class
            );

    @Test
    void defaultPollingModeRegistersRelayPublisherAndReportsPollingHealth() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(OutboxRelayPublisher.class);
            assertThat(context).hasSingleBean(OutboxModeHealthIndicator.class);

            OutboxProperties properties = context.getBean(OutboxProperties.class);
            assertThat(properties.getMode()).isEqualTo(OutboxRelayMode.POLLING);
            assertThat(properties.getPublicationName()).isEqualTo("nexuspay_outbox_pub");

            Health health = context.getBean(OutboxModeHealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails())
                    .containsEntry("mode", "polling")
                    .containsEntry("topic", Topics.LEDGER_EVENTS_V1)
                    .containsEntry("publicationName", "nexuspay_outbox_pub")
                    .containsEntry("pollingEnabled", true);
        });
    }

    @Test
    void cdcModeDisablesRelayPublisherAndReportsCdcHealthWhileKeepingOutboxWrites() {
        contextRunner
                .withPropertyValues(
                        "nexuspay.ledger.outbox.mode=cdc",
                        "nexuspay.ledger.outbox.publication-name=nexuspay_outbox_pub"
                )
                .run(context -> {
                    assertThat(context).doesNotHaveBean(OutboxRelayPublisher.class);
                    assertThat(context).hasSingleBean(OutboxModeHealthIndicator.class);
                    assertThat(context).hasSingleBean(LedgerService.class);

                    OutboxProperties properties = context.getBean(OutboxProperties.class);
                    assertThat(properties.getMode()).isEqualTo(OutboxRelayMode.CDC);

                    Health health = context.getBean(OutboxModeHealthIndicator.class).health();
                    assertThat(health.getStatus()).isEqualTo(Status.UP);
                    assertThat(health.getDetails())
                            .containsEntry("mode", "cdc")
                            .containsEntry("topic", Topics.LEDGER_EVENTS_V1)
                            .containsEntry("publicationName", "nexuspay_outbox_pub")
                            .containsEntry("pollingEnabled", false);

                    // Ensure LedgerService still persists outbox_events atomically in CDC mode
                    AccountRepository accountRepository = context.getBean(AccountRepository.class);
                    OutboxEventRepository outboxEventRepository = context.getBean(OutboxEventRepository.class);
                    LedgerService ledgerService = context.getBean(LedgerService.class);

                    when(accountRepository.existsByAccountNumber("ACC-CDC-1")).thenReturn(false);
                    when(accountRepository.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));
                    when(outboxEventRepository.save(any(OutboxEventEntity.class))).thenAnswer(inv -> inv.getArgument(0));

                    ledgerService.createAccount(
                            new CreateAccountRequest("ACC-CDC-1", "CDC Holder", "USD", new BigDecimal("100.00")),
                            "corr-cdc-unit",
                            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
                    );

                    ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
                    verify(outboxEventRepository).save(captor.capture());
                    OutboxEventEntity savedEvent = captor.getValue();
                    assertThat(savedEvent.getStatus()).isEqualTo(OutboxEvent.OutboxStatus.PENDING);
                    assertThat(savedEvent.getTopic()).isEqualTo(Topics.LEDGER_EVENTS_V1);
                    assertThat(savedEvent.getEventType()).isEqualTo("ACCOUNT_CREATED");
                    assertThat(savedEvent.getCorrelationId()).isEqualTo("corr-cdc-unit");
                });
    }

    @Configuration
    @EnableConfigurationProperties(OutboxProperties.class)
    static class OutboxTestDependencies {

        @Bean
        AccountRepository accountRepository() {
            return mock(AccountRepository.class);
        }

        @Bean
        TransferRepository transferRepository() {
            return mock(TransferRepository.class);
        }

        @Bean
        LedgerEntryRepository ledgerEntryRepository() {
            return mock(LedgerEntryRepository.class);
        }

        @Bean
        IdempotencyKeyRepository idempotencyKeyRepository() {
            return mock(IdempotencyKeyRepository.class);
        }

        @Bean
        OutboxEventRepository outboxEventRepository() {
            return mock(OutboxEventRepository.class);
        }

        @Bean
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafkaTemplate() {
            return mock(KafkaTemplate.class);
        }

        @Bean
        JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }

        @Bean
        LedgerService ledgerService(
                AccountRepository accountRepository,
                TransferRepository transferRepository,
                LedgerEntryRepository ledgerEntryRepository,
                IdempotencyKeyRepository idempotencyKeyRepository,
                OutboxEventRepository outboxEventRepository,
                JsonMapper jsonMapper,
                OutboxProperties outboxProperties
        ) {
            return new LedgerService(
                    accountRepository,
                    transferRepository,
                    ledgerEntryRepository,
                    idempotencyKeyRepository,
                    outboxEventRepository,
                    jsonMapper,
                    outboxProperties.getTopic(),
                    24L
            );
        }
    }
}
