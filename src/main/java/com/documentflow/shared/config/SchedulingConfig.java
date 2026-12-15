package com.documentflow.shared.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Liga o {@code @Scheduled}. Para desligar as tarefas (os testes fazem isso), use
 * {@code documentflow.scheduling.enabled=false}: a chave está em cada componente agendado, porque
 * outra biblioteca também pode ligar o agendamento.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig {
}
