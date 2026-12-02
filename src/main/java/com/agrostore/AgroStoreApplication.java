package com.agrostore;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class AgroStoreApplication {
    public static void main(String[] args) {
        SpringApplication.run(AgroStoreApplication.class, args);
    }
}
