package com.novicebank.account.infrastructure.in.messaging;

import com.novicebank.account.application.port.in.CaptureFundsCommand;
import com.novicebank.account.application.port.in.CaptureFundsUseCase;
import com.novicebank.account.application.port.in.PostInternalTransferCommand;
import com.novicebank.account.application.port.in.PostInternalTransferUseCase;
import com.novicebank.account.application.port.in.ReleaseFundsCommand;
import com.novicebank.account.application.port.in.ReleaseFundsUseCase;
import com.novicebank.account.application.port.in.ReserveFundsCommand;
import com.novicebank.account.application.port.in.ReserveFundsUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class LedgerCommandListener {

    private final LedgerCommandReader reader;
    private final PostInternalTransferUseCase postInternalTransfer;
    private final ReserveFundsUseCase reserveFunds;
    private final CaptureFundsUseCase captureFunds;
    private final ReleaseFundsUseCase releaseFunds;

    LedgerCommandListener(LedgerCommandReader reader, PostInternalTransferUseCase postInternalTransfer,
                          ReserveFundsUseCase reserveFunds, CaptureFundsUseCase captureFunds,
                          ReleaseFundsUseCase releaseFunds) {
        this.reader = reader;
        this.postInternalTransfer = postInternalTransfer;
        this.reserveFunds = reserveFunds;
        this.captureFunds = captureFunds;
        this.releaseFunds = releaseFunds;
    }

    @KafkaListener(id = "ledger-commands", topics = "${novicebank.messaging.ledger-commands-topic}")
    void onCommand(ConsumerRecord<String, String> record) {
        switch (reader.read(record.value())) {
            case PostInternalTransferCommand command -> postInternalTransfer.post(command);
            case ReserveFundsCommand command -> reserveFunds.reserve(command);
            case CaptureFundsCommand command -> captureFunds.capture(command);
            case ReleaseFundsCommand command -> releaseFunds.release(command);
        }
    }
}
