package com.novicebank.e2e.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class Mailbox {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI api;
    private final HttpClient http = HttpClient.newHttpClient();

    Mailbox(URI api) {
        this.api = api;
    }

    public List<Email> emailsAbout(UUID transferId) {
        String query = URLEncoder.encode("\"" + transferId + "\"", StandardCharsets.UTF_8);
        List<Email> emails = new ArrayList<>();
        for (JsonNode summary : get("/api/v1/search?limit=50&query=" + query).path("messages")) {
            JsonNode message = get("/api/v1/message/" + summary.path("ID").asString());
            List<String> to = new ArrayList<>();
            message.path("To").forEach(recipient -> to.add(recipient.path("Address").asString()));
            emails.add(new Email(to, message.path("Subject").asString(), message.path("Text").asString()));
        }
        return emails;
    }

    private JsonNode get(String path) {
        try {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(api.resolve(path)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Mailpit answered " + response.statusCode() + " to " + path);
            }
            return JSON.readTree(response.body());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public record Email(List<String> to, String subject, String text) {
    }
}
