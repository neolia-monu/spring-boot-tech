package io.nexuspay.settlement.batch;

import io.micrometer.core.instrument.MeterRegistry;
import io.nexuspay.settlement.config.SettlementProperties;
import io.nexuspay.settlement.domain.PendingSettlementTransfer;
import io.nexuspay.settlement.domain.PendingSettlementTransferRepository;
import io.nexuspay.settlement.domain.SettlementBatchRepository;
import io.nexuspay.settlement.domain.SettlementItemRepository;
import io.nexuspay.settlement.exception.InvalidSettlementException;
import io.nexuspay.settlement.exception.TransientSettlementException;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.database.JdbcCursorItemReader;
import org.springframework.batch.infrastructure.item.database.builder.JdbcCursorItemReaderBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.sql.Date;
import java.time.LocalDate;
import java.util.UUID;

@Configuration
public class SettlementBatchConfig {

    public static final String DAILY_SETTLEMENT_JOB = "dailySettlementJob";
    public static final String DAILY_SETTLEMENT_STEP = "dailySettlementStep";

    @Bean
    @StepScope
    public JdbcCursorItemReader<PendingSettlementTransfer> pendingTransferReader(
            DataSource dataSource,
            @Value("#{jobParameters['settlementDate']}") String settlementDateParam
    ) {
        LocalDate settlementDate = settlementDateParam != null ? LocalDate.parse(settlementDateParam) : LocalDate.now();
        return new JdbcCursorItemReaderBuilder<PendingSettlementTransfer>()
                .name("pendingTransferReader")
                .dataSource(dataSource)
                .sql("""
                        SELECT id, transfer_reference, source_account_id, destination_account_id,
                               amount, currency, settlement_date
                        FROM pending_settlement_transfers
                        WHERE settlement_date = ? AND status = 'COMPLETED'
                        ORDER BY id
                        """)
                .preparedStatementSetter(ps -> ps.setDate(1, Date.valueOf(settlementDate)))
                .fetchSize(100)
                .verifyCursorPosition(false)
                .rowMapper((rs, rowNum) -> PendingSettlementTransfer.pending(
                        rs.getObject("id", UUID.class),
                        rs.getString("transfer_reference"),
                        rs.getObject("source_account_id", UUID.class),
                        rs.getObject("destination_account_id", UUID.class),
                        rs.getBigDecimal("amount"),
                        rs.getString("currency"),
                        rs.getDate("settlement_date").toLocalDate()
                ))
                .build();
    }

    @Bean
    public SettlementItemProcessor settlementItemProcessor(SettlementProperties properties) {
        return new SettlementItemProcessor(properties);
    }

    @Bean
    @StepScope
    public SettlementItemWriter settlementItemWriter(
            SettlementBatchRepository batchRepository,
            SettlementItemRepository itemRepository,
            PendingSettlementTransferRepository transferRepository,
            SettlementProperties properties
    ) {
        return new SettlementItemWriter(batchRepository, itemRepository, transferRepository, properties);
    }

    @Bean
    public SettlementMetricsListener settlementMetricsListener(
            MeterRegistry meterRegistry,
            SettlementBatchRepository batchRepository
    ) {
        return new SettlementMetricsListener(meterRegistry, batchRepository);
    }

    @Bean
    public Step dailySettlementStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            JdbcCursorItemReader<PendingSettlementTransfer> pendingTransferReader,
            SettlementItemProcessor settlementItemProcessor,
            SettlementItemWriter settlementItemWriter,
            SettlementMetricsListener metricsListener,
            SettlementProperties properties
    ) {
        return new StepBuilder(DAILY_SETTLEMENT_STEP, jobRepository)
                .<PendingSettlementTransfer, PendingSettlementTransfer>chunk(properties.getChunkSize())
                .transactionManager(transactionManager)
                .reader(pendingTransferReader)
                .processor(settlementItemProcessor)
                .writer(settlementItemWriter)
                .faultTolerant()
                .skip(InvalidSettlementException.class)
                .skipLimit(properties.getSkipLimit())
                .retry(TransientSettlementException.class)
                .retryLimit(properties.getRetryLimit())
                .listener(metricsListener)
                .build();
    }

    @Bean
    public Job dailySettlementJob(
            JobRepository jobRepository,
            Step dailySettlementStep,
            SettlementMetricsListener metricsListener
    ) {
        return new JobBuilder(DAILY_SETTLEMENT_JOB, jobRepository)
                .listener(metricsListener)
                .start(dailySettlementStep)
                .build();
    }
}
