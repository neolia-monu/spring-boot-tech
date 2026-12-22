package io.nexuspay.query.grpc;

import io.grpc.ManagedChannel;
import io.nexuspay.grpc.ledger.v1.LedgerGrpcServiceGrpc;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;

@Configuration
@ConditionalOnProperty(name = "nexuspay.account-query.transport", havingValue = "grpc")
public class LedgerGrpcTransportConfiguration {

    @Bean
    LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub ledgerGrpcBlockingStub(GrpcChannelFactory channelFactory) {
        ManagedChannel channel = channelFactory.createChannel("ledger");
        return LedgerGrpcServiceGrpc.newBlockingStub(channel);
    }
}
