package io.nexuspay.settlement.api;

import io.nexuspay.common.api.ApiConstants;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.settlement.batch.SettlementBatchConfig;
import io.nexuspay.settlement.domain.SettlementBatch;
import io.nexuspay.settlement.domain.SettlementBatchRepository;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(ApiConstants.SETTLEMENTS_PATH)
public class SettlementController {

    private final JobOperator jobOperator;
    private final JobRepository jobRepository;
    private final Job dailySettlementJob;
    private final SettlementBatchRepository batchRepository;

    public SettlementController(
            JobOperator jobOperator,
            JobRepository jobRepository,
            Job dailySettlementJob,
            SettlementBatchRepository batchRepository
    ) {
        this.jobOperator = jobOperator;
        this.jobRepository = jobRepository;
        this.dailySettlementJob = dailySettlementJob;
        this.batchRepository = batchRepository;
    }

    @PostMapping("/run")
    public ResponseEntity<SettlementExecutionResponse> runSettlement(
            @RequestBody(required = false) SettlementRunRequest request
    ) throws Exception {
        LocalDate settlementDate = (request != null && request.settlementDate() != null)
                ? request.settlementDate()
                : LocalDate.now();

        JobParameters parameters = new JobParametersBuilder()
                .addString("settlementDate", settlementDate.toString())
                .addString("runId", UUID.randomUUID().toString())
                .toJobParameters();

        JobExecution execution = jobOperator.start(dailySettlementJob, parameters);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(toExecutionResponse(execution, settlementDate));
    }

    @GetMapping("/executions/{id}")
    public SettlementExecutionResponse getExecution(@PathVariable long id) {
        JobExecution execution = jobRepository.getJobExecution(id);
        if (execution == null) {
            throw new ResourceNotFoundException("Settlement job execution not found: " + id);
        }
        String dateParam = execution.getJobParameters().getString("settlementDate");
        LocalDate settlementDate = dateParam != null ? LocalDate.parse(dateParam) : null;
        return toExecutionResponse(execution, settlementDate);
    }

    @GetMapping("/batches")
    public List<SettlementBatchResponse> listBatches(
            @RequestParam(required = false) LocalDate settlementDate
    ) {
        List<SettlementBatch> batches = settlementDate != null
                ? batchRepository.findBySettlementDateOrderByCreatedAtDesc(settlementDate)
                : batchRepository.findAllByOrderByCreatedAtDesc();
        return batches.stream().map(SettlementBatchResponse::from).toList();
    }

    private SettlementExecutionResponse toExecutionResponse(JobExecution execution, LocalDate settlementDate) {
        long readCount = execution.getStepExecutions().stream().mapToLong(StepExecution::getReadCount).sum();
        long writeCount = execution.getStepExecutions().stream().mapToLong(StepExecution::getWriteCount).sum();
        long skipCount = execution.getStepExecutions().stream().mapToLong(StepExecution::getSkipCount).sum();

        return new SettlementExecutionResponse(
                execution.getId(),
                SettlementBatchConfig.DAILY_SETTLEMENT_JOB,
                settlementDate,
                execution.getStatus().name(),
                execution.getExitStatus().getExitCode(),
                readCount,
                writeCount,
                skipCount
        );
    }
}
