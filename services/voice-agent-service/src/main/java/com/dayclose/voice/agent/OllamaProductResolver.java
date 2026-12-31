package com.dayclose.voice.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.http.MediaType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
@org.springframework.context.annotation.Profile("demo")
public class OllamaProductResolver {
    private static final Logger log = LoggerFactory.getLogger(OllamaProductResolver.class);
    private static final Set<String> CATALOG = Set.of("iPhone 15 Pro", "iPhone 14", "iPad Air",
        "MacBook Pro 14", "Apple Watch Series 9", "AirPods Pro");
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String model;

    public OllamaProductResolver(ObjectMapper mapper,
        @Value("${dayclose.ollama.model:qwen3.5:2b}") String model) {
        this.mapper = mapper;
        this.model = model;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(40));
        this.client = RestClient.builder().requestFactory(factory).baseUrl("http://127.0.0.1:11434").build();
    }

    // Only resolve a product for a read-only stock lookup. The model never writes reservations.
    public Optional<String> resolve(String transcript) {
        var prompt = """
            Match the user's stock inquiry to one item in this catalog:
            AirPods Pro (wireless earbuds), iPhone 15 Pro, iPhone 14,
            iPad Air (tablet), MacBook Pro 14 (laptop), Apple Watch Series 9 (smartwatch).
            Return only JSON with one key, product, and its exact catalog name.
            Example: {"product":"AirPods Pro"}
            If the user names a model not listed or is not asking about a product, return {"product":""}.
            """;
        try {
            JsonNode raw = client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON).body(Map.of(
                "model", model, "stream", false, "think", false, "format", "json",
                "options", Map.of("temperature", 0, "num_predict", 80),
                "messages", List.of(Map.of("role", "system", "content", prompt),
                                    Map.of("role", "user", "content", transcript))
            )).retrieve().body(JsonNode.class);
            if (raw == null) return Optional.empty();
            String name = mapper.readTree(raw.path("message").path("content").asText(""))
                .path("product").asText("");
            return CATALOG.contains(name) ? Optional.of(name) : Optional.empty();
        } catch (Exception error) {
            log.warn("Local model lookup unavailable: {}", error.getClass().getSimpleName());
            // Missing or slow local model must not break deterministic stock lookup.
            return Optional.empty();
        }
    }
}
