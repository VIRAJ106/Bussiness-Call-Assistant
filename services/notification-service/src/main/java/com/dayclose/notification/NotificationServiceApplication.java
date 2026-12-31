package com.dayclose.notification;

import com.dayclose.events.*;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

@Import({RabbitTopology.class, Inbox.class})
@SpringBootApplication
@ComponentScan(basePackages = {"com.dayclose.notification", "com.dayclose.web"})
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }
}
