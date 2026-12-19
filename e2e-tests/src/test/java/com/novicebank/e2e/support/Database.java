package com.novicebank.e2e.support;

import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;

public final class Database {

    private final GenericContainer<?> postgres;
    private final String name;

    Database(GenericContainer<?> postgres, String name) {
        this.postgres = postgres;
        this.name = name;
    }

    public List<String> rows(String sql) {
        try {
            ExecResult result = postgres.execInContainer("psql", "-U", "postgres", "-d", name, "-v",
                    "ON_ERROR_STOP=1", "-tAF", "|", "-c", sql);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("Query on " + name + " failed: " + result.getStderr());
            }
            return Arrays.stream(result.getStdout().split("\\R")).filter(row -> !row.isBlank()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public String value(String sql) {
        List<String> rows = rows(sql);
        if (rows.size() != 1) {
            throw new IllegalStateException("Expected one row from " + name + " but got " + rows);
        }
        return rows.getFirst();
    }
}
