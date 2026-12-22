package io.nexuspay.settlement.batch;

import io.nexuspay.settlement.config.SettlementProperties;
import io.nexuspay.settlement.domain.PendingSettlementTransfer;
import io.nexuspay.settlement.domain.PendingSettlementTransferRepository;
import io.nexuspay.settlement.domain.SettlementBatch;
import io.nexuspay.settlement.domain.SettlementBatchRepository;
import io.nexuspay.settlement.domain.SettlementItem;
import io.nexuspay.settlement.domain.SettlementItemRepository;
import org.springframework.batch.core.annotation.BeforeStep;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;

import java.time.Instant;
import java.time.LocalDate;

public class SettlementItemWriter implements ItemWriter<PendingSettlementTransfer> {

    private final SettlementBatchRepository batchRepository;
    private final SettlementItemRepository itemRepository;
    private final PendingSettlementTransferRepository transferRepository;
    private final SettlementProperties properties;

    private long jobExecutionId;
    private LocalDate settlementDate;

    public SettlementItemWriter(
            SettlementBatchRepository batchRepository,
            SettlementItemRepository itemRepository,
            PendingSettlementTransferRepository transferRepository,
            SettlementProperties properties
    ) {
        this.batchRepository = batchRepository;
        this.itemRepository = itemRepository;
        this.transferRepository = transferRepository;
        this.properties = properties;
    }

    @BeforeStep
    public void beforeStep(StepExecution stepExecution) {
        this.jobExecutionId = stepExecution.getJobExecution().getId();
        String dateParam = stepExecution.getJobExecution().getJobParameters().getString("settlementDate");
        this.settlementDate = dateParam != null ? LocalDate.parse(dateParam) : LocalDate.now();
    }

    @Override
    public void write(Chunk<? extends PendingSettlementTransfer> chunk) {
        if (chunk.isEmpty()) {
            return;
        }

        SettlementBatch batch = batchRepository
                .findBySettlementDateAndJobExecutionId(settlementDate, jobExecutionId)
                .orElseGet(() -> batchRepository.save(
                        SettlementBatch.create(settlementDate, jobExecutionId, properties.getCurrency())));

        Instant now = Instant.now();
        for (PendingSettlementTransfer transfer : chunk.getItems()) {
            batch.addItem(transfer.getAmount());
            itemRepository.save(SettlementItem.of(batch.getId(), transfer, now));

            PendingSettlementTransfer managed = transferRepository.findById(transfer.getId())
                    .orElse(transfer);
            managed.markSettled(now);
            transferRepository.save(managed);
        }

        batchRepository.save(batch);
    }
}
