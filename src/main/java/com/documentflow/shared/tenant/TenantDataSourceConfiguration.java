package com.documentflow.shared.tenant;

import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Envolve o {@link DataSource} da aplicação. O Flyway liga com o usuário dele e não passa por aqui. */
@Configuration(proxyBeanMethods = false)
class TenantDataSourceConfiguration {

    @Bean
    static BeanPostProcessor tenantDataSourceWrapper() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                return bean instanceof DataSource dataSource ? new TenantDataSource(dataSource) : bean;
            }
        };
    }
}
