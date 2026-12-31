package com.dayclose.commitment.saga;

import com.dayclose.commitment.api.dto.CreateCommitmentRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/** Read-only validation before queueing. Inventory validates again under lock at decision time. */
@Component
public class ReservationLookup {
    private final RestTemplateBuilder builder;

    public ReservationLookup(RestTemplateBuilder builder,
                             @Value("${INVENTORY_SERVICE_URI:http://localhost:8082}") String url) {
        this.builder = builder.rootUri(url).connectTimeout(Duration.ofSeconds(2)).readTimeout(Duration.ofSeconds(5));
    }

    record Hold(UUID id, UUID commitmentId, UUID itemId, UUID locationId, int qty, String customerRef, String state) {}

    private <T> T get(UUID tenant, String path, Class<T> type, UUID id) {
        RestTemplate client = builder.defaultHeader("X-Tenant-Id", tenant.toString()).build();
        try {
            return Objects.requireNonNull(client.getForObject(path, type, id));
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound missing) {
            throw new IllegalArgumentException("Unknown reservation");
        } catch (RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Inventory unavailable");
        }
    }

    public UUID lookup(UUID tenant, UUID reservation) {
        return get(tenant, "/v1/reservations/{id}", Hold.class, reservation).commitmentId();
    }

    public void verify(UUID tenant, UUID id, CreateCommitmentRequest request) {
        var holds = get(tenant, "/v1/reservations?commitmentId={id}", Hold[].class, id);
        if (holds.length != request.lines().size() || !request.lines().stream().allMatch(line ->
                Arrays.stream(holds).anyMatch(h -> "held".equals(h.state()) && h.id().equals(line.reservationId())
                        && h.qty() == line.qty() && h.itemId().equals(line.itemId())
                        && h.locationId().equals(line.locationId()) && Objects.equals(h.customerRef(), request.customerRef())))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order must match all its inventory holds");
        }
    }
}
