package io.nexuspay.graphql;

import io.nexuspay.graphql.config.GraphQlGatewayProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(GraphQlGatewayProperties.class)
public class GraphQlGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GraphQlGatewayApplication.class, args);
    }
}
