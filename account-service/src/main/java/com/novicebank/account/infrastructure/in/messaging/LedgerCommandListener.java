package com.novicebank.account.infrastructure.in.messaging;

import com.novicebank.account.application.port.in.PostInternalTransferUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class LedgerCommandListener {

    private final LedgerCommandReader reader;
    private final PostInternalTransferUseCase postInternalTransfer;

    LedgerCommandListener(LedgerCommandReader reader, PostInternalTransferUseCase postInternalTransfer) {
        this.reader = reader;
        this.postInternalTransfer = postInternalTransfer;
    }

    @KafkaListener(id = "ledger-commands", topics = "${novicebank.messaging.ledger-commands-topic}")
    void onCommand(ConsumerRecord<String, String> record) {
        postInternalTransfer.post(reader.read(record.value()));
    }
}
