package com.dayclose.events;

import org.springframework.amqp.core.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

import static com.dayclose.events.EventTypes.*;

/** Declare the durable routes even when a consumer is offline at first publish. */
@Configuration
public class RabbitTopology {
    public static final String STOCK = "dayclose.inventory.decisions";
    public static final String RESULTS = "dayclose.commitment.results";
    public static final String NOTICES = "dayclose.notification.outcomes";

    @Bean
    Declarables workflowRoutes() {
        var exchange = new TopicExchange(EXCHANGE);
        var routes = new ArrayList<Declarable>();
        routes.add(exchange);
        bind(routes, exchange, STOCK, COMMITMENT_APPROVED, COMMITMENT_REJECTED);
        bind(routes, exchange, RESULTS, STOCK_RESOLVED);
        bind(routes, exchange, NOTICES, COMMITMENT_COMMITTED, COMMITMENT_FAILED, COMMITMENT_DECLINED);
        return new Declarables(routes);
    }

    private void bind(List<Declarable> routes, TopicExchange exchange, String name, String... types) {
        var failed = QueueBuilder.durable(name + ".dead").build();
        var queue = QueueBuilder.durable(name).deadLetterExchange("")
                .deadLetterRoutingKey(failed.getName()).build();
        routes.add(queue);
        routes.add(failed);
        for (String type : types) routes.add(BindingBuilder.bind(queue).to(exchange).with(type));
    }
}
