package com.documentflow.processing.relay;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/** A mensagem é só o id do job; tudo o mais está no banco. */
@Component
class RabbitJobTransport implements JobTransport {

    private static final Logger log = LoggerFactory.getLogger(RabbitJobTransport.class);
    private static final int CONFIRM_SECONDS = 5;

    private final RabbitTemplate rabbit;

    RabbitJobTransport(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    @Override
    public boolean publish(UUID jobId) {
        Message message = MessageBuilder.withBody(jobId.toString().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        CorrelationData correlation = new CorrelationData(jobId.toString());
        try {
            rabbit.send("", RabbitTopology.JOBS, message, correlation);
            var confirm = correlation.getFuture().get(CONFIRM_SECONDS, TimeUnit.SECONDS);
            boolean stored = confirm.ack() && correlation.getReturned() == null;
            if (!stored) {
                log.warn("A fila não aceitou o aviso do job {}: ack={}, devolvido={}", jobId, confirm.ack(),
                        correlation.getReturned() != null);
            }
            return stored;
        } catch (AmqpException | ExecutionException | TimeoutException e) {
            log.warn("Fila indisponível: o job {} será avisado depois ({})", jobId, e.getClass().getSimpleName());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
