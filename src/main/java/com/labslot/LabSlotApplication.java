package com.labslot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class LabSlotApplication {

    public static void main(String[] args) {
        SpringApplication.run(LabSlotApplication.class, args);
    }
}
