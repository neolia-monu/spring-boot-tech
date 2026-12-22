package io.nexuspay.graphql.config;

import com.apollographql.federation.graphqljava.Federation;
import com.apollographql.federation.graphqljava._Entity;
import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.analysis.MaxQueryDepthInstrumentation;
import graphql.schema.GraphQLObjectType;
import io.nexuspay.graphql.client.AccountQueryClient;
import io.nexuspay.graphql.client.LedgerClient;
import io.nexuspay.graphql.client.SettlementClient;
import io.nexuspay.graphql.model.AccountView;
import io.nexuspay.graphql.model.SettlementBatchView;
import io.nexuspay.graphql.model.TransferView;
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Configuration
public class FederationConfiguration {

    @Bean
    public GraphQlSourceBuilderCustomizer federationSchemaCustomizer(
            AccountQueryClient accountQueryClient,
            LedgerClient ledgerClient,
            SettlementClient settlementClient
    ) {
        return builder -> builder.schemaFactory((typeDefinitionRegistry, runtimeWiring) ->
                Federation.transform(typeDefinitionRegistry, runtimeWiring)
                        .fetchEntities(env -> {
                            List<Map<String, Object>> representations = env.getArgument(_Entity.argumentName);
                            return representations.stream()
                                    .map(rep -> resolveEntity(rep, accountQueryClient, ledgerClient, settlementClient))
                                    .toList();
                        })
                        .resolveEntityType(env -> {
                            Object src = env.getObject();
                            if (src instanceof AccountView) {
                                return (GraphQLObjectType) env.getSchema().getType("Account");
                            }
                            if (src instanceof TransferView) {
                                return (GraphQLObjectType) env.getSchema().getType("Transfer");
                            }
                            if (src instanceof SettlementBatchView) {
                                return (GraphQLObjectType) env.getSchema().getType("SettlementBatch");
                            }
                            return null;
                        })
                        .build()
        );
    }

    @Bean
    public MaxQueryDepthInstrumentation maxQueryDepthInstrumentation(GraphQlGatewayProperties properties) {
        return new MaxQueryDepthInstrumentation(properties.limits().maxDepth());
    }

    @Bean
    public MaxQueryComplexityInstrumentation maxQueryComplexityInstrumentation(GraphQlGatewayProperties properties) {
        return new MaxQueryComplexityInstrumentation(properties.limits().maxComplexity());
    }

    private Object resolveEntity(
            Map<String, Object> representation,
            AccountQueryClient accountQueryClient,
            LedgerClient ledgerClient,
            SettlementClient settlementClient
    ) {
        String typeName = String.valueOf(representation.get("__typename"));
        Object rawId = representation.get("id");
        if (rawId == null) {
            return null;
        }
        String id = rawId.toString();

        return switch (typeName) {
            case "Account" -> accountQueryClient.getAccount(UUID.fromString(id));
            case "Transfer" -> ledgerClient.getTransfer(UUID.fromString(id));
            case "SettlementBatch" -> settlementClient.listBatches(null).batches().stream()
                    .filter(batch -> id.equals(batch.id()))
                    .findFirst()
                    .orElse(null);
            default -> null;
        };
    }
}
