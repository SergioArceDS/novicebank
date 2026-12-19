package com.novicebank.account.application.port.in;

import java.util.UUID;

public sealed interface LedgerCommand
        permits PostInternalTransferCommand, ReserveFundsCommand, CaptureFundsCommand, ReleaseFundsCommand {

    UUID messageId();

    UUID transferId();
}
