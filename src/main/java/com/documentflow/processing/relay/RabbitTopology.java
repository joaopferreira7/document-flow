package com.documentflow.processing.relay;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Filas duráveis do tipo quorum. A segunda recebe só o que não pôde ser interpretado. Mudar os
 * argumentos de uma fila que já existe exige apagá-la no broker.
 */
@Configuration(proxyBeanMethods = false)
class RabbitTopology {

    static final String JOBS = "documentflow.jobs";
    static final String DEAD_LETTERS = "documentflow.jobs.dead";

    @Bean
    Queue jobsQueue() {
        return QueueBuilder.durable(JOBS).quorum()
                .deadLetterExchange("")
                .deadLetterRoutingKey(DEAD_LETTERS)
                .build();
    }

    @Bean
    Queue deadLetterQueue() {
        return QueueBuilder.durable(DEAD_LETTERS).quorum().build();
    }
}
