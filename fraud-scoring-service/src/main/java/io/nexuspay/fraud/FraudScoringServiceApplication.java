package io.nexuspay.fraud;

import io.nexuspay.fraud.scoring.FraudScoringProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(FraudScoringProperties.class)
public class FraudScoringServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(FraudScoringServiceApplication.class, args);
    }
}
