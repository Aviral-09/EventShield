package com.eventshield;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class EventShieldApplication {
    public static void main(String[] args) {
        System.setProperty("spring.config.name", "shield-application");
        SpringApplication.run(EventShieldApplication.class, args);
    }
}
