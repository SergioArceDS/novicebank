package com.novicebank.e2e.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ServiceLogs {

    private static final Pattern TRACE = Pattern.compile("\\[([0-9a-f]{32})-[0-9a-f]{16}]");

    private ServiceLogs() {
    }

    public static List<String> lines(ServiceProcess service) {
        try {
            return Files.readAllLines(service.log(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Optional<String> traceIdOf(List<ServiceProcess> services, String message) {
        return services.stream()
                .map(service -> traceIdOf(service, message))
                .flatMap(Optional::stream)
                .findFirst();
    }

    public static Optional<String> traceIdOf(ServiceProcess service, String message) {
        return lines(service).stream()
                .filter(line -> line.contains(message))
                .map(TRACE::matcher)
                .filter(Matcher::find)
                .map(matcher -> matcher.group(1))
                .findFirst();
    }

    public static String content(Path log) {
        try {
            return Files.readString(log, StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
