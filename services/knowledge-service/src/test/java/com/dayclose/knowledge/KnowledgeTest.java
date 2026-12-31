package com.dayclose.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class KnowledgeTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<KnowledgeBase.Source> sources = List.of(
            new KnowledgeBase.Source(UUID.randomUUID(), "Returns", "faq", 1, "Keep your receipt."));

    @Test
    void chunksAreBoundedAndKeepParagraphsSeparate() {
        String body = "Short paragraph.\n\n" + "x".repeat(1601);
        var chunks = KnowledgeBase.split(body);
        assertEquals(4, chunks.size());
        assertEquals("Short paragraph.", chunks.getFirst());
        assertTrue(chunks.stream().allMatch(chunk -> chunk.length() <= 800));
    }

    @Test
    void noSourcesMeansNoGeneration() {
        var generator = new AnswerGenerator("http://127.0.0.1:1", "test", mapper);
        assertEquals("no_match", generator.generate("Returns?", List.of()).mode());
    }

    @Test
    void localModelReceivesEvidenceAndFailsBackToSource() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var prompt = new AtomicReference<String>();
        server.createContext("/api/chat", exchange -> {
            prompt.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] reply = "{\"message\":{\"content\":\"A receipt is required [1].\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length);
            try (var out = exchange.getResponseBody()) { out.write(reply); }
        });
        server.start();
        var generator = new AnswerGenerator("http://127.0.0.1:" + server.getAddress().getPort(), "test", mapper);
        try {
            var answer = generator.generate("Returns?", sources);
            assertTrue(prompt.get().contains("Keep your receipt."));
            assertTrue(prompt.get().contains("Returns?"));
            assertEquals("ollama", answer.mode());
            assertEquals(sources, answer.sources());
            assertEquals("A receipt is required [1].", answer.answer());
        } finally {
            server.stop(0);
        }
        assertEquals("Keep your receipt.", generator.generate("Returns?", sources).answer());
    }
}
