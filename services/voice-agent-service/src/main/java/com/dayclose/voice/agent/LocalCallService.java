package com.dayclose.voice.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Component
@org.springframework.context.annotation.Profile("demo")
public class LocalCallService {
    public static final String PRODUCT_PROMPT = "I can check stock or place a temporary hold. Which product are you looking for?";
    private record Product(String name, int stock, String... aliases) {}
    public record Hold(String id, String product, int quantity, long expiresAt) {}
    public static final class Context {
        private Product product;
        private int pending;
    }
    private static final List<Product> PRODUCTS = List.of(
        new Product("iPhone 15 Pro", 5, "iphone 15 pro", "iphone 15", "iphone"),
        new Product("iPhone 14", 0, "iphone 14"),
        new Product("iPad Air", 8, "ipad air", "ipad"),
        new Product("MacBook Pro 14", 3, "macbook pro 14", "macbook pro", "macbook"),
        new Product("Apple Watch Series 9", 6, "apple watch series 9", "apple watch"),
        new Product("AirPods Pro", 12, "airpods pro", "airpods"));
    private static final Pattern QUANTITY = Pattern.compile("\\b([0-9]+|one|two|three|four|five|six|seven|eight|nine|ten)\\b");
    private final Path file;
    private final ObjectMapper mapper;

    public LocalCallService(@Value("${dayclose.demo.holds-file:./data/demo-holds.json}") String file, ObjectMapper mapper) {
        this.file = Path.of(file).toAbsolutePath();
        this.mapper = mapper;
    }

    public synchronized String reply(Context context, String message) throws IOException {
        String text = message.toLowerCase(Locale.ROOT).trim();
        if (text.matches("(?s)^(no|cancel|never mind)[.! ]*$") && context.pending > 0) {
            context.pending = 0;
            return "Okay, I haven't placed a hold.";
        }
        if (text.matches("(?s)^(yes|confirm|yes please|go ahead)[.! ]*$")) {
            if (context.pending == 0) return "There is no hold waiting for confirmation.";
            var holds = activeHolds();
            int qty = context.pending;
            var product = context.product;
            context.pending = 0;
            if (qty > available(product, holds)) return "There isn't enough stock left to place that hold.";
            String id = UUID.randomUUID().toString();
            holds.add(new Hold(id, product.name(), qty, Instant.now().plusSeconds(1800).getEpochSecond()));
            save(holds);
            return "I placed a 30-minute hold for " + qty + " × " + product.name() +
                ". Your reference is " + id + ". This is not a confirmed order.";
        }
        context.pending = 0;
        var bestAlias = "";
        Product matched = null;
        for (Product product : PRODUCTS) {
            for (String alias : product.aliases()) {
                if (alias.length() > bestAlias.length() && Pattern.compile("\\b" + Pattern.quote(alias) + "\\b").matcher(text).find()) {
                    bestAlias = alias;
                    matched = product;
                }
            }
        }
        if (matched != null && bestAlias.equals("iphone") &&
                text.matches("(?s).*\\biphone\\s+(?:[0-9]+|duo|se|x|xr)\\b.*")) {
            matched = null;
        }
        if (text.matches("(?s).*\\b(catalog|products|what do you sell|what do you have)\\b.*")) {
            return "Our demo catalog includes iPhone 15 Pro, iPhone 14, iPad Air, MacBook Pro 14, Apple Watch Series 9, and AirPods Pro.";
        }
        if (text.matches("(?s).*\\b(hours|open today|close today)\\b.*")) return "Demo store hours are 10 AM to 8 PM IST.";
        if (matched != null) {
            context.product = matched;
            context.pending = 0;
        }
        boolean reserve = text.matches("(?s).*\\b(reserve|hold|buy|order|take)\\b.*");
        boolean followUp = text.matches("(?s).*\\b(it|one|another|them|stock|left|available)\\b.*");
        if (matched == null && (text.contains("iphone ") || text.contains("samsung"))) {
            context.product = null;
            context.pending = 0;
            return "I don't see that product in the demo catalog.";
        }
        Product product = matched != null ? matched : (followUp || (reserve && QUANTITY.matcher(text).find())) ? context.product : null;
        if (product == null) return reserve ? "Which product would you like to reserve?" : PRODUCT_PROMPT;
        int available = available(product, activeHolds());
        if (!reserve) return available == 0 ? product.name() + " is out of stock." :
            product.name() + " has " + available + " unit(s) available.";
        var quantity = QUANTITY.matcher(bestAlias.isEmpty() ? text : text.replace(bestAlias, " "));
        int qty = 1;
        if (quantity.find()) {
            int word = List.of("one","two","three","four","five","six","seven","eight","nine","ten").indexOf(quantity.group());
            qty = word < 0 ? (quantity.group().length() > 6 ? Integer.MAX_VALUE : Integer.parseInt(quantity.group())) : word + 1;
        }
        if (qty < 1) return "Please choose a positive quantity.";
        if (qty > available) return "I can't hold " + qty + " unit(s); " + product.name() + " has " + available + " available.";
        context.pending = qty;
        return "Please confirm: hold " + qty + " × " + product.name() + " for 30 minutes? Say yes or no.";
    }

    private int available(Product product, List<Hold> holds) {
        return product.stock() - holds.stream().filter(h -> h.product().equals(product.name())).mapToInt(Hold::quantity).sum();
    }

    private List<Hold> activeHolds() throws IOException {
        if (!Files.exists(file)) return new ArrayList<>();
        List<Hold> holds = mapper.readValue(file.toFile(), new TypeReference<ArrayList<Hold>>() {});
        long now = Instant.now().getEpochSecond();
        holds.removeIf(hold -> hold.expiresAt() <= now);
        return holds;
    }

    private void save(List<Hold> holds) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "hold-", ".tmp");
        try {
            mapper.writeValue(temp.toFile(), holds);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
