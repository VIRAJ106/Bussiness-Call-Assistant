package com.dayclose.inventory;

import com.dayclose.events.*;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

@Import({RabbitTopology.class, Inbox.class, Outbox.class})
@SpringBootApplication
@ComponentScan(basePackages = {"com.dayclose.inventory", "com.dayclose.web"})
public class InventoryServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}
