package com.novicebank.transfer.infrastructure.in.messaging;

import com.novicebank.transfer.application.port.in.RecordLedgerOutcomeUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class LedgerEventListener {

    private final LedgerEventReader reader;
    private final RecordLedgerOutcomeUseCase recordLedgerOutcome;

    LedgerEventListener(LedgerEventReader reader, RecordLedgerOutcomeUseCase recordLedgerOutcome) {
        this.reader = reader;
        this.recordLedgerOutcome = recordLedgerOutcome;
    }

    @KafkaListener(id = "ledger-events", topics = "${novicebank.messaging.ledger-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        recordLedgerOutcome.record(reader.read(record.value()));
    }
}
