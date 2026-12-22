package io.nexuspay.settlement.batch;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.nexuspay.settlement.domain.PendingSettlementTransfer;
import io.nexuspay.settlement.domain.SettlementBatch;
import io.nexuspay.settlement.domain.SettlementBatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.listener.SkipListener;
import org.springframework.batch.core.step.StepExecution;

import java.time.LocalDate;

public class SettlementMetricsListener
        implements JobExecutionListener, SkipListener<PendingSettlementTransfer, PendingSettlementTransfer> {

    private static final Logger log = LoggerFactory.getLogger(SettlementMetricsListener.class);

    private final MeterRegistry meterRegistry;
    private final SettlementBatchRepository batchRepository;

    private final Counter jobsCompleted;
    private final Counter jobsFailed;
    private final Counter itemsSettled;

    public SettlementMetricsListener(MeterRegistry meterRegistry, SettlementBatchRepository batchRepository) {
        this.meterRegistry = meterRegistry;
        this.batchRepository = batchRepository;
        this.jobsCompleted = Counter.builder("nexuspay.settlement.jobs.completed")
                .description("Total completed settlement batch jobs")
                .register(meterRegistry);
        this.jobsFailed = Counter.builder("nexuspay.settlement.jobs.failed")
                .description("Total failed settlement batch jobs")
                .register(meterRegistry);
        this.itemsSettled = Counter.builder("nexuspay.settlement.items.settled")
                .description("Total transfers settled by batch jobs")
                .register(meterRegistry);
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        long written = jobExecution.getStepExecutions().stream()
                .mapToLong(StepExecution::getWriteCount)
                .sum();
        long skipped = jobExecution.getStepExecutions().stream()
                .mapToLong(StepExecution::getSkipCount)
                .sum();

        if (written > 0) {
            itemsSettled.increment(written);
        }

        if (jobExecution.getStatus() == BatchStatus.COMPLETED) {
            jobsCompleted.increment();
        } else {
            jobsFailed.increment();
        }

        String dateParam = jobExecution.getJobParameters().getString("settlementDate");
        if (dateParam != null) {
            LocalDate settlementDate = LocalDate.parse(dateParam);
            batchRepository.findBySettlementDateAndJobExecutionId(settlementDate, jobExecution.getId())
                    .ifPresent(batch -> {
                        String status = jobExecution.getStatus() == BatchStatus.COMPLETED
                                ? SettlementBatch.STATUS_COMPLETED
                                : SettlementBatch.STATUS_FAILED;
                        batch.updateCompletion(Math.toIntExact(skipped), status);
                        batchRepository.save(batch);
                    });
        }

        log.info("Settlement job execution {} finished with status={} written={} skipped={}",
                jobExecution.getId(), jobExecution.getStatus(), written, skipped);
    }

    @Override
    public void onSkipInRead(Throwable t) {
        meterRegistry.counter("nexuspay.settlement.items.skipped", "phase", "read").increment();
        log.warn("Skipped settlement item during READ phase: {}", t.getMessage());
    }

    @Override
    public void onSkipInProcess(PendingSettlementTransfer item, Throwable t) {
        meterRegistry.counter("nexuspay.settlement.items.skipped", "phase", "process").increment();
        log.warn("Audit: skipped settlement transfer ref={} during PROCESS phase: {}",
                item.getTransferReference(), t.getMessage());
    }

    @Override
    public void onSkipInWrite(PendingSettlementTransfer item, Throwable t) {
        meterRegistry.counter("nexuspay.settlement.items.skipped", "phase", "write").increment();
        log.warn("Audit: skipped settlement transfer ref={} during WRITE phase: {}",
                item.getTransferReference(), t.getMessage());
    }
}
