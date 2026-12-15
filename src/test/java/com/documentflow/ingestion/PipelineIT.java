package com.documentflow.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.TestcontainersConfiguration;
import com.documentflow.processing.Job;
import com.documentflow.processing.relay.JobRelay;
import com.documentflow.processing.worker.JobWorker;
import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.MutableClock;
import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * O pipeline de ponta a ponta, com Postgres e RabbitMQ reais. O agendamento fica desligado: cada
 * teste chama o relay e a recuperação quando quer, e o relógio anda só quando o teste manda.
 */
@Import(MutableClock.Configuration.class)
@ExtendWith(OutputCaptureExtension.class)
class PipelineIT extends ApiIntegrationTest {

    private static final String QUEUE = "documentflow.jobs";
    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired
    private JobRelay relay;
    @Autowired
    private JobWorker worker;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private MutableClock clock;
    @Autowired
    private RabbitMQContainer broker;
    @Autowired
    private RabbitTemplate rabbit;
    @Autowired
    private RabbitAdmin rabbitAdmin;
    @Autowired
    private RabbitListenerEndpointRegistry listeners;
    @Autowired
    private MeterRegistry meters;
    @MockitoSpyBean
    private IngestionHandler handler;

    private Session owner;

    @BeforeEach
    void start() throws Exception {
        clock.reset();
        // jobs que um teste anterior deixou esperando não podem atrapalhar este
        jdbc.sql("UPDATE processing_job SET status = 'DEAD' WHERE status IN ('PENDING', 'RUNNING')").update();
        owner = register("Pipeline");
    }

    @Test
    void anUploadedDocumentIsProcessedOnce() throws Exception {
        String correlationId = "teste-correlacao-123";
        String body = mvc.perform(multipart("/api/v1/documents")
                        .file(new MockMultipartFile("file", "nota.xml", null, nfeXml()))
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .header("X-Correlation-Id", correlationId))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        assertThat(job(id)).containsEntry("status", "PENDING").containsEntry("attempts", 0)
                .containsEntry("correlation_id", correlationId);

        relay.dispatchDue();

        awaitStatus(id, "PROCESSED");
        assertThat(transitions(id)).containsExactly("QUEUED", "PROCESSING", "PROCESSED");
        assertThat(job(id)).containsEntry("status", "SUCCEEDED").containsEntry("attempts", 1);
    }

    @Test
    void nothingIsLostWhileTheBrokerIsDown() throws Exception {
        List<String> ids = new ArrayList<>();
        rabbitmqctl("stop_app");
        try {
            for (int i = 0; i < 3; i++) {
                ids.add(uploadOk(owner, nfeXml()));
            }
            assertThat(relay.dispatchDue()).isZero();
            for (String id : ids) {
                assertThat(statusOf(id)).isEqualTo("QUEUED");
                assertThat(job(id)).containsEntry("status", "PENDING").containsEntry("dispatched_at", null);
            }
        } finally {
            rabbitmqctl("start_app");
        }

        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
            relay.dispatchDue();
            for (String id : ids) {
                assertThat(statusOf(id)).isEqualTo("PROCESSED");
            }
        });
        for (String id : ids) {
            assertThat(transitions(id)).containsExactly("QUEUED", "PROCESSING", "PROCESSED");
        }
    }

    /** O aviso chegou ao broker, mas se perdeu antes de um worker recebê-lo. */
    @Test
    void aLostMessageIsSentAgainAfterAWhile() throws Exception {
        String id = uploadOk(owner, nfeXml());
        listeners.stop();
        try {
            assertThat(relay.dispatchDue()).isEqualTo(1);
            rabbitAdmin.purgeQueue(QUEUE, false);
        } finally {
            listeners.start();
        }
        assertThat(relay.dispatchDue()).as("acabou de ser avisado").isZero();

        clock.advance(Duration.ofMinutes(6));
        assertThat(relay.dispatchDue()).isEqualTo(1);
        awaitStatus(id, "PROCESSED");
    }

    @Test
    void aJobTakenFromADeadWorkerIsFinishedByAnotherAndTheLateResultIsDiscarded(CapturedOutput output)
            throws Exception {
        String id = uploadOk(owner, nfeXml());
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        AtomicBoolean lateResultApplied = new AtomicBoolean();
        doAnswer(invocation -> {
            if (runs.incrementAndGet() > 1) {
                return invocation.callRealMethod();
            }
            // o primeiro worker trava no meio do trabalho
            release.await(60, TimeUnit.SECONDS);
            Runnable real = (Runnable) invocation.callRealMethod();
            return (Runnable) () -> {
                lateResultApplied.set(true);
                real.run();
            };
        }).when(handler).run(argThat(job -> isFor(job, id)));

        try {
            relay.dispatchDue();
            await().atMost(WAIT).until(() -> runs.get() == 1);
            assertThat(worker.recoverStuck()).as("ainda dentro do tempo limite").isZero();

            clock.advance(Duration.ofMinutes(6));
            assertThat(worker.recoverStuck()).isEqualTo(1);
            assertThat(statusOf(id)).isEqualTo("QUEUED");

            clock.advance(Duration.ofMinutes(1));
            relay.dispatchDue();
            awaitStatus(id, "PROCESSED");
        } finally {
            release.countDown();
        }

        await().atMost(WAIT).until(() -> output.getAll().contains("resultado descartado"));
        assertThat(lateResultApplied).isFalse();
        assertThat(transitions(id))
                .containsExactly("QUEUED", "PROCESSING", "QUEUED", "PROCESSING", "PROCESSED");
        assertThat(job(id)).containsEntry("status", "SUCCEEDED").containsEntry("attempts", 2);
    }

    @Test
    void aRepeatedMessageDoesNothing() throws Exception {
        String id = uploadOk(owner, nfeXml());
        relay.dispatchDue();
        awaitStatus(id, "PROCESSED");

        rabbit.convertAndSend("", QUEUE, job(id).get("id").toString());

        verify(handler, after(1500).times(1)).run(argThat(job -> isFor(job, id)));
        assertThat(transitions(id)).containsExactly("QUEUED", "PROCESSING", "PROCESSED");
    }

    @Test
    void transientFailuresRetryWithGrowingWaitsAndThenGiveUpUntilReprocessed() throws Exception {
        String id = uploadOk(owner, nfeXml());
        Path file = storedFile(id);
        byte[] original = Files.readAllBytes(file);
        Files.delete(file);

        List<Duration> waits = List.of(Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10),
                Duration.ofHours(1));
        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThat(relay.dispatchDue()).isEqualTo(1);
            awaitAttempt(id, attempt, "PENDING");
            assertThat(statusOf(id)).isEqualTo("QUEUED");
            // uma mensagem adiantada não fura a espera
            rabbit.convertAndSend("", QUEUE, job(id).get("id").toString());
            clock.advance(waits.get(attempt - 1).minusSeconds(5));
            assertThat(relay.dispatchDue()).as("antes da hora, tentativa %s", attempt).isZero();
            clock.advance(Duration.ofSeconds(10));
        }
        assertThat(relay.dispatchDue()).isEqualTo(1);
        awaitAttempt(id, 5, "DEAD");
        mvc.perform(as(owner, get("/api/v1/documents/" + id)))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.statusReason").value(
                        "As tentativas de processamento acabaram. Reprocesse o documento."));
        assertThat(job(id)).containsEntry("last_error_message", "NoSuchFileException");

        Files.write(file, original);
        mvc.perform(as(owner, post("/api/v1/documents/" + id + "/reprocess")))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("QUEUED"));
        relay.dispatchDue();
        awaitStatus(id, "PROCESSED");
    }

    @Test
    void aChangedFileIsRejectedWithoutRetrying() throws Exception {
        String id = uploadOk(owner, nfeXml());
        Files.writeString(storedFile(id), "outro conteúdo");

        relay.dispatchDue();

        awaitStatus(id, "REJECTED");
        mvc.perform(as(owner, get("/api/v1/documents/" + id)))
                .andExpect(jsonPath("$.statusReason").value("O arquivo guardado não confere com o enviado."));
        assertThat(job(id)).containsEntry("status", "FAILED").containsEntry("attempts", 1)
                .containsEntry("last_error_code", "FILE_CHANGED");
        clock.advance(Duration.ofHours(2));
        assertThat(relay.dispatchDue()).isZero();
    }

    @Test
    void reprocessingFollowsTheRulesOfEachProfile() throws Exception {
        Session admin = addMember(owner, "ADMIN");
        Session analyst = addMember(owner, "ANALYST");
        String id = uploadOk(analyst, nfeXml());

        mvc.perform(as(admin, post("/api/v1/documents/" + id + "/reprocess"))).andExpect(status().isConflict());

        relay.dispatchDue();
        awaitStatus(id, "PROCESSED");
        mvc.perform(as(analyst, post("/api/v1/documents/" + id + "/reprocess"))).andExpect(status().isForbidden());

        mvc.perform(as(admin, post("/api/v1/documents/" + id + "/reprocess"))).andExpect(status().isAccepted());
        mvc.perform(as(admin, post("/api/v1/documents/" + id + "/reprocess"))).andExpect(status().isConflict());
        relay.dispatchDue();
        awaitStatus(id, "PROCESSED");
        assertThat(jdbc.sql("SELECT count(*) FROM processing_job WHERE document_id = :id AND status = 'SUCCEEDED'")
                .param("id", UUID.fromString(id)).query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void aMessageThatIsNotAJobIdGoesToTheDeadLetterQueue() {
        rabbit.convertAndSend("", QUEUE, "isto não é um id");

        await().atMost(WAIT).until(() -> rabbit.receive(QUEUE + ".dead") != null);
    }

    @Test
    void theQueueSizeAndAgeAreMeasured() throws Exception {
        uploadOk(owner, nfeXml());
        uploadOk(owner, nfeXml());
        clock.advance(Duration.ofMinutes(3));

        assertThat(meters.get("documentflow.jobs").tag("status", "PENDING").gauge().value()).isEqualTo(2);
        assertThat(meters.get("documentflow.jobs.oldest.pending.age").gauge().value())
                .isBetween(180.0, 240.0);
    }

    private void rabbitmqctl(String command) throws IOException, InterruptedException {
        assertThat(broker.execInContainer("rabbitmqctl", command).getExitCode()).isZero();
    }

    private static boolean isFor(Job job, String documentId) {
        return job != null && job.documentId().equals(UUID.fromString(documentId));
    }

    private String statusOf(String documentId) throws Exception {
        String body = mvc.perform(as(owner, get("/api/v1/documents/" + documentId)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.status");
    }

    private void awaitStatus(String documentId, String expected) {
        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(documentId)).isEqualTo(expected));
    }

    private void awaitAttempt(String documentId, int attempts, String status) {
        await().atMost(WAIT).untilAsserted(() -> assertThat(job(documentId))
                .containsEntry("attempts", attempts).containsEntry("status", status));
    }

    /** Estados pelos quais o documento passou, em ordem. */
    private List<String> transitions(String documentId) throws Exception {
        String body = mvc.perform(as(owner, get("/api/v1/documents/" + documentId + "/history?size=50")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.content[*].toStatus");
    }

    /** O job mais recente do documento. */
    private Map<String, Object> job(String documentId) {
        return jdbc.sql("SELECT * FROM processing_job WHERE document_id = :id ORDER BY created_at DESC, id DESC LIMIT 1")
                .param("id", UUID.fromString(documentId)).query().singleRow();
    }

    private Path storedFile(String documentId) {
        String key = jdbc.sql("SELECT storage_key FROM document WHERE id = :id")
                .param("id", UUID.fromString(documentId)).query(String.class).single();
        return TestcontainersConfiguration.STORAGE_ROOT.resolve(key);
    }
}
