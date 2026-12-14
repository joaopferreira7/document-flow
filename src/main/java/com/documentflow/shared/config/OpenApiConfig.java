package com.documentflow.shared.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

    @Bean
    OpenAPI documentFlowApi() {
        return new OpenAPI().info(new Info()
                .title("DocumentFlow API")
                .version("v1")
                .description("Conferência automática de nota fiscal, pedido de compra e pagamento."));
    }
}
