package com.documentflow.processing.relay;

import com.documentflow.processing.worker.JobWorker;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
class RabbitJobListener {

    private final JobWorker worker;

    RabbitJobListener(JobWorker worker) {
        this.worker = worker;
    }

    @RabbitListener(queues = RabbitTopology.JOBS)
    void receive(Message message) {
        UUID jobId;
        try {
            jobId = UUID.fromString(new String(message.getBody(), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            // vai para a fila de mensagens mortas; as tentativas de um job são controladas no banco
            throw new AmqpRejectAndDontRequeueException("A mensagem não é um id de job");
        }
        worker.execute(jobId);
    }
}
