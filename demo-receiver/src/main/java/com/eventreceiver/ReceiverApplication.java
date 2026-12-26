package com.eventreceiver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ReceiverApplication {
    public static void main(String[] args) {
        System.setProperty("spring.config.name", "receiver-application");
        SpringApplication.run(ReceiverApplication.class, args);
    }
}
