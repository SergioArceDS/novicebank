package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.application.port.in.TransferPosition;
import com.novicebank.transfer.application.port.in.TransferView;
import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

public interface TransferReader {

    Optional<TransferView> findByIdAndInitiator(TransferId id, CustomerId initiator);

    List<TransferView> findByInitiator(CustomerId initiator, @Nullable TransferStatus status,
                                       @Nullable TransferPosition after, int limit);
}
