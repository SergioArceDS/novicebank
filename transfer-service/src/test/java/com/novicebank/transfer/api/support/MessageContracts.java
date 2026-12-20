package com.novicebank.transfer.api.support;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

public final class MessageContracts {

    private static final Path DIRECTORY = Path.of(System.getProperty("novicebank.contracts.dir", "../contracts"))
            .resolve("kafka").toAbsolutePath().normalize();
    private static final Map<String, String> SCHEMAS = Map.ofEntries(
            Map.entry("PostInternalTransfer", "post-internal-transfer.v1.schema.json"),
            Map.entry("InternalTransferPosted", "internal-transfer-posted.v1.schema.json"),
            Map.entry("LedgerCommandRejected", "ledger-command-rejected.v1.schema.json"),
            Map.entry("ReserveFunds", "reserve-funds.v1.schema.json"),
            Map.entry("FundsReserved", "funds-reserved.v1.schema.json"),
            Map.entry("CaptureFunds", "capture-funds.v1.schema.json"),
            Map.entry("FundsCaptured", "funds-captured.v1.schema.json"),
            Map.entry("ReleaseFunds", "release-funds.v1.schema.json"),
            Map.entry("FundsReleased", "funds-released.v1.schema.json"),
            Map.entry("TransferCompleted", "transfer-completed.v1.schema.json"),
            Map.entry("TransferRejected", "transfer-rejected.v1.schema.json"),
            Map.entry("TransferUnderReview", "transfer-under-review.v1.schema.json"));
    private static final String BASE_IRI = "https://contracts.novicebank.invalid/kafka/";
    private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
            registry -> registry.schemas(MessageContracts::read));
    private static final Map<String, Schema> LOADED = new ConcurrentHashMap<>();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private MessageContracts() {
    }

    public static void assertConforms(String message) {
        assertThat(violations(message)).as("violations of the contract of %s", message).isEmpty();
    }

    public static List<String> violations(String message) {
        JsonNode node = JSON.readTree(message);
        String type = node.path("type").asString("");
        String file = SCHEMAS.get(type);
        assertThat(file).as("contract for message type '%s'", type).isNotNull();
        Schema schema = LOADED.computeIfAbsent(file,
                name -> REGISTRY.getSchema(SchemaLocation.of(BASE_IRI + name)));
        return schema.validate(node).stream().map(com.networknt.schema.Error::toString).toList();
    }

    private static @Nullable String read(String iri) {
        if (!iri.startsWith(BASE_IRI)) {
            return null;
        }
        try {
            return Files.readString(DIRECTORY.resolve(iri.substring(BASE_IRI.length())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
