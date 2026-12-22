package io.nexuspay.settlement.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "nexuspay.settlement.schedule.enabled", havingValue = "true")
public class SettlementScheduler {

    private static final Logger log = LoggerFactory.getLogger(SettlementScheduler.class);

    private final JobOperator jobOperator;
    private final Job dailySettlementJob;

    public SettlementScheduler(JobOperator jobOperator, Job dailySettlementJob) {
        this.jobOperator = jobOperator;
        this.dailySettlementJob = dailySettlementJob;
    }

    @Scheduled(cron = "${nexuspay.settlement.schedule.cron:0 0 2 * * *}")
    public void runNightlySettlement() throws Exception {
        LocalDate settlementDate = LocalDate.now().minusDays(1);
        log.info("Triggering scheduled nightly settlement for {}", settlementDate);
        JobParameters parameters = new JobParametersBuilder()
                .addString("settlementDate", settlementDate.toString())
                .addString("runId", UUID.randomUUID().toString())
                .toJobParameters();
        jobOperator.start(dailySettlementJob, parameters);
    }
}
