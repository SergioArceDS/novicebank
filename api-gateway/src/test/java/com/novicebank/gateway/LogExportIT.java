package com.novicebank.gateway;

import com.novicebank.gateway.support.CapturedLogs;
import com.novicebank.gateway.support.GatewayIntegrationTest;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import io.opentelemetry.sdk.logs.SdkLoggerProvider;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.http.HttpResponse;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LogExportIT extends GatewayIntegrationTest {

    private static final AttributeKey<String> SERVICE_NAME = AttributeKey.stringKey("service.name");

    @Autowired
    private SdkLoggerProvider loggerProvider;

    @Autowired
    private CapturedLogs.Exporter exporter;

    @Autowired
    private OpenTelemetry openTelemetry;

    @BeforeEach
    void bindTheLogAppenderToThisContext() {
        OpenTelemetryAppender.install(openTelemetry);
    }

    @Test
    void exportsApplicationLogsWithTheTraceOfTheRequest() {
        ACCOUNT_SERVICE.respondAfter(UPSTREAM_TIMEOUT.plusMillis(500));

        HttpResponse<String> response = send(authorized("/api/v1/accounts"));
        String traceId = json(response).get("traceId").asString();
        loggerProvider.forceFlush().join(5, TimeUnit.SECONDS);

        assertThat(response.statusCode()).isEqualTo(504);
        assertThat(exporter.records())
                .filteredOn(log -> log.getSpanContext().getTraceId().equals(traceId))
                .filteredOn(log -> body(log).equals("Upstream service did not respond in time for GET /api/v1/accounts"))
                .singleElement()
                .satisfies(log -> {
                    assertThat(log.getSeverity()).isEqualTo(Severity.WARN);
                    assertThat(log.getResource().getAttribute(SERVICE_NAME)).isEqualTo("api-gateway");
                });
    }

    private static String body(LogRecordData log) {
        return log.getBodyValue() == null ? "" : log.getBodyValue().asString();
    }
}
