package com.dayclose.voice.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/** A bounded call flow. Only an explicit confirmation can submit the server-side offer. */
@Service
@Profile("live")
public class LiveAgent {
    private final RestClient inventory;
    private final RestClient commitments;
    private final RestClient knowledge;
    private static final List<String> WORDS = List.of("one","two","three","four","five","six","seven","eight","nine","ten");
    private static final Pattern INTENT = Pattern.compile("\\b(?:reserve|hold|order|buy)\\b");
    private static final Pattern QUANTITY = Pattern.compile("\\b([0-9]+|" + String.join("|", WORDS) + ")\\b");

    public LiveAgent(@Value("${INVENTORY_SERVICE_URI:http://localhost:8082}") String inventory,
                     @Value("${COMMITMENT_SERVICE_URI:http://localhost:8083}") String commitments,
                     @Value("${KNOWLEDGE_SERVICE_URI:http://localhost:8084}") String knowledge) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(25));
        var builder = RestClient.builder().requestFactory(factory);
        this.inventory = builder.baseUrl(inventory).build();
        this.commitments = builder.baseUrl(commitments).build();
        this.knowledge = builder.baseUrl(knowledge).build();
    }

    public record Product(UUID id, String name, String sku, int pricePaise, boolean active, String currency) {}
    record Level(UUID locationId, int onHand, int reserved) {
        int available() { return onHand - reserved; }
    }
    public record Offer(UUID id, UUID location, int qty) {}
    public record Context(Product product, Offer offer) {}
    public record Reply(String reply, Context context, UUID commitmentId, String tool) {}
    record Answer(String answer) {}
    record Created(UUID id, String state) {}
    record Hold(@com.fasterxml.jackson.annotation.JsonProperty("reservation_id") UUID id) {}

    public Reply respond(UUID tenant, String customer, String transcript, Context previous) {
        String text = transcript.strip().toLowerCase(Locale.ROOT);
        if (text.matches("(yes|yes please|confirm|go ahead)[.! ]*")) {
            if (previous.offer() == null) return say("There is no pending hold to confirm.", previous.product(), null);
            return submit(tenant, customer, previous);
        }
        if (text.matches("(no|cancel|never mind)[.! ]*")) return say("No new hold was placed.", null, null);
        var matches = new ArrayList<Product>();
        for (int offset = 0; matches.size() < 2; offset += 100) {
            var products = inventory.get().uri("/v1/items?offset={offset}", offset)
                    .header("X-Tenant-Id", tenant.toString()).retrieve().body(Product[].class);
            Arrays.stream(Objects.requireNonNull(products)).filter(Product::active)
                    .filter(p -> mentions(text, p.name()) || mentions(text, p.sku())).forEach(matches::add);
            if (products.length < 100) break;
        }
        if (matches.size() > 1) return say("Please give me one exact product SKU.", null, null);
        boolean reserve = INTENT.matcher(text).find();
        Product product = matches.isEmpty() ? null : matches.getFirst();
        if (product == null && (text.matches("(?:reserve|hold|order|buy) (?:it|them|[0-9]+|" +
                String.join("|", WORDS) + ")[.! ]*") || text.matches("(price|stock|how many|how much)[? ]*"))) {
            product = previous.product();
        }
        if (product == null && reserve) return say("Which exact product or SKU would you like to hold?", null, null);
        if (product == null) {
            var result = knowledge.post().uri("/v1/knowledge/ask").header("X-Tenant-Id", tenant.toString())
                    .body(Map.of("question", transcript)).retrieve().body(Answer.class);
            return new Reply(Objects.requireNonNull(result).answer(), new Context(null, null), null, "knowledge");
        }
        var levels = inventory.get().uri("/v1/stock?itemId={id}", product.id())
                .header("X-Tenant-Id", tenant.toString()).retrieve().body(Level[].class);
        var best = Arrays.stream(Objects.requireNonNull(levels)).max(Comparator.comparingInt(Level::available));
        int available = best.map(Level::available).orElse(0);
        String price = product.currency() + " " + BigDecimal.valueOf(product.pricePaise(), 2);
        if (!reserve) return say(product.name() + " costs " + price + " each. " + available
                + " available at one location.", product, null);
        int qty = quantity(text, product);
        if (qty < 1 || qty > available || !product.currency().equals("INR")
                || (long) qty * product.pricePaise() > Integer.MAX_VALUE) {
            return say("I can't place that hold. " + available + " available at one location.", product, null);
        }
        var offer = new Offer(UUID.randomUUID(), best.orElseThrow().locationId(), qty);
        return say("Please confirm a 30-minute hold for " + qty + " × " + product.name() + " at " + price
                + " each and submit the order for review. Say yes or no.", product, offer);
    }

    static boolean mentions(String text, String name) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name.toLowerCase(Locale.ROOT))
                + "(?![\\p{L}\\p{N}])").matcher(text).find();
    }

    static int quantity(String text, Product product) {
        String rest = text.replace(product.name().toLowerCase(Locale.ROOT), " ")
                .replace(product.sku().toLowerCase(Locale.ROOT), " ");
        if (rest.matches(".*(?:-\\s*\\d|\\d[.,]\\d).*")) return 0;
        var quantity = QUANTITY.matcher(rest);
        if (!quantity.find()) return 1;
        String value = quantity.group();
        if (quantity.find()) return 0;
        int word = WORDS.indexOf(value);
        return word >= 0 ? word + 1 : value.length() > 6 ? 0 : Integer.parseInt(value);
    }

    private Reply submit(UUID tenant, String customer, Context context) {
        var product = context.product();
        var offer = context.offer();
        var request = new HashMap<String, Object>();
        request.put("commitmentId", offer.id());
        request.put("customerRef", customer);
        request.put("itemId", product.id());
        request.put("locationId", offer.location());
        request.put("qty", offer.qty());
        Hold hold;
        try {
            hold = inventory.post().uri("/v1/reservations").header("X-Tenant-Id", tenant.toString())
                    .body(request).retrieve().body(Hold.class);
        } catch (org.springframework.web.client.HttpClientErrorException.Conflict conflict) {
            // A prior submit may have succeeded before its HTTP reply was lost.
            try {
                var existing = commitments.get().uri("/v1/commitments/{id}", offer.id())
                        .header("X-Tenant-Id", tenant.toString()).retrieve().body(Created.class);
                return submitted(Objects.requireNonNull(existing), product);
            } catch (org.springframework.web.client.HttpClientErrorException.NotFound missing) {
                return say("That hold is unavailable. Please check stock again.", product, null);
            }
        }
        var order = new HashMap<String, Object>();
        order.put("commitmentId", offer.id());
        order.put("customerRef", customer);
        order.put("type", "order");
        order.put("lines", List.of(Map.of("itemId", product.id(), "locationId", offer.location(),
                "reservationId", Objects.requireNonNull(hold).id(), "qty", offer.qty(), "pricePaise", product.pricePaise())));
        var created = commitments.post().uri("/v1/commitments").header("X-Tenant-Id", tenant.toString())
                .body(order).retrieve().body(Created.class);
        return submitted(Objects.requireNonNull(created), product);
    }

    private Reply submitted(Created created, Product product) {
        String state = switch (created.state()) {
            case "PENDING_APPROVAL" -> "Awaiting owner review.";
            case "COMMITTED" -> "Your order is confirmed.";
            case "REJECTED", "FAILED" -> "Your order could not be confirmed.";
            default -> "Awaiting stock confirmation.";
        };
        return new Reply("Your request was submitted. Reference " + created.id() + ". " + state,
                new Context(product, null), created.id(), "submit_order");
    }

    private Reply say(String text, Product product, Offer offer) {
        return new Reply(text, new Context(product, offer), null, product == null ? "dialogue" : "stock");
    }
}
