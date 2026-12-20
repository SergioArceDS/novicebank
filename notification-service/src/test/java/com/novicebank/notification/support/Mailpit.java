package com.novicebank.notification.support;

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

public final class Mailpit {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String apiUrl;
    private final HttpClient http = HttpClient.newHttpClient();

    public Mailpit(String apiUrl) {
        this.apiUrl = apiUrl;
    }

    public List<Email> messagesTo(String address) {
        String query = URLEncoder.encode("to:\"" + address + "\"", StandardCharsets.UTF_8);
        List<Email> emails = new ArrayList<>();
        for (JsonNode summary : get("/api/v1/search?query=" + query).path("messages")) {
            JsonNode message = get("/api/v1/message/" + summary.path("ID").asString());
            List<String> to = new ArrayList<>();
            message.path("To").forEach(recipient -> to.add(recipient.path("Address").asString()));
            emails.add(new Email(message.path("From").path("Name").asString(),
                    message.path("From").path("Address").asString(), to, message.path("Subject").asString(),
                    message.path("Text").asString()));
        }
        return emails;
    }

    private JsonNode get(String path) {
        try {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(apiUrl + path)).build(),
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

    public record Email(String fromName, String fromAddress, List<String> to, String subject, String text) {
    }
}
