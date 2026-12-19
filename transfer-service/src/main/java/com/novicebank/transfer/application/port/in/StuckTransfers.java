package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.TransferStatus;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record StuckTransfers(List<Group> groups) {

    public record Group(TransferStatus status, long count, List<UUID> oldest) {

        public Group {
            Objects.requireNonNull(status, "status");
            oldest = List.copyOf(oldest);
        }
    }

    public StuckTransfers {
        groups = List.copyOf(groups);
    }

    public long countOf(TransferStatus status) {
        return groups.stream().filter(group -> group.status() == status).mapToLong(Group::count).sum();
    }
}
