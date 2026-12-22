package io.nexuspay.settlement;

import io.nexuspay.settlement.config.SettlementProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(SettlementProperties.class)
public class SettlementBatchApplication {

    public static void main(String[] args) {
        SpringApplication.run(SettlementBatchApplication.class, args);
    }
}
