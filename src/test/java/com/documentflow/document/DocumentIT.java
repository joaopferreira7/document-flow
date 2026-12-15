package com.documentflow.document;

import java.util.UUID;
import static org.hamcrest.Matchers.contains;
import static com.documentflow.TestcontainersConfiguration.STORAGE_ROOT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class DocumentIT extends ApiIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void uploadStoresTheFileAndQueuesTheDocument() throws Exception {
        Session owner = register("Envio");
        byte[] content = nfeXml();

        String body = upload(owner, "nota 8812.xml", content, null)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.type").value("NFE"))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.originalFilename").value("nota 8812.xml"))
                .andExpect(jsonPath("$.contentType").value("application/xml"))
                .andExpect(jsonPath("$.sizeBytes").value(content.length))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        assertThat(filesOf(owner)).hasSize(1).first().satisfies(f -> assertThat(Files.readAllBytes(f)).isEqualTo(content));
        mvc.perform(as(owner, get("/api/v1/documents/" + id + "/history")))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].toStatus").value("QUEUED"))
                .andExpect(jsonPath("$.content[0].fromStatus").doesNotExist())
                .andExpect(jsonPath("$.content[0].actorUserId").value(owner.userId()));
        assertThat(auditCount(id, "DOCUMENT_UPLOADED")).isEqualTo(1);
    }

    @Test
    void uploadAnswersWithALocationHeader() throws Exception {
        Session owner = register("Location");

        var response = upload(owner, "nota.xml", nfeXml(), null).andExpect(status().isAccepted()).andReturn()
                .getResponse();

        String id = JsonPath.read(response.getContentAsString(), "$.id");
        assertThat(response.getHeader("Location")).isEqualTo("/api/v1/documents/" + id);
    }

    @Test
    void identicalFileIsRefusedPointingToTheExistingDocument() throws Exception {
        Session owner = register("Duplicado");
        byte[] content = nfeXml();
        String first = uploadOk(owner, content);

        upload(owner, "outro-nome.xml", content, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.documentId").value(first));

        assertThat(filesOf(owner)).hasSize(1);
    }

    @Test
    void concurrentUploadsOfTheSameFileCreateOneDocument() throws Exception {
        Session owner = register("Corrida");
        byte[] content = nfeXml();
        List<Integer> statuses = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var calls = Stream.generate(() -> executor.submit(() -> upload(owner, "nota.xml", content, null)
                    .andReturn().getResponse().getStatus())).limit(8).toList();
            for (var call : calls) {
                statuses.add(call.get());
            }
        }

        assertThat(statuses).containsOnly(202, 409).filteredOn(s -> s == 202).hasSize(1);
        assertThat(filesOf(owner)).hasSize(1);
    }

    @Test
    void csvNeedsTheKindAndPdfIsAccepted() throws Exception {
        Session owner = register("Tipos");
        byte[] csv = "numero;valor\n4471;10,00\n".getBytes(StandardCharsets.UTF_8);

        upload(owner, "pedidos.csv", csv, null).andExpect(status().isBadRequest());
        upload(owner, "pedidos.csv", csv, "NAO_EXISTE").andExpect(status().isBadRequest());
        upload(owner, "pedidos.csv", csv, "PURCHASE_ORDER_CSV").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.type").value("PURCHASE_ORDER_CSV"));
        upload(owner, "danfe.pdf", "%PDF-1.7\nconteudo".getBytes(StandardCharsets.UTF_8), null)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.type").value("DANFE_PDF"));
    }

    @Test
    void hostileFilesAreRefusedAndLeaveNothingOnDisk() throws Exception {
        Session owner = register("Hostil");
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
        byte[] xxe = ("<!DOCTYPE nfeProc [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><nfeProc>&x;</nfeProc>")
                .getBytes(StandardCharsets.UTF_8);
        byte[] tooBigXml = nfeXml("a".repeat(2 * 1024 * 1024));
        byte[] tooBig = new byte[10 * 1024 * 1024 + 1];

        upload(owner, "foto.pdf", png, null).andExpect(status().isUnsupportedMediaType());
        upload(owner, "nota.xml", png, null).andExpect(status().isUnsupportedMediaType());
        upload(owner, "programa.exe", nfeXml(), null).andExpect(status().isUnsupportedMediaType());
        upload(owner, "nota.xml", new byte[0], null).andExpect(status().isUnsupportedMediaType());
        upload(owner, "nota.xml", xxe, null).andExpect(status().isBadRequest());
        upload(owner, "grande.xml", tooBigXml, null).andExpect(status().isContentTooLarge());
        upload(owner, "grande.pdf", tooBig, null).andExpect(status().isContentTooLarge());
        for (String name : new String[] {"../../nota.xml", "..\\..\\nota.xml", "nota\r\nX: y.xml",
                "a".repeat(300) + ".xml"}) {
            upload(owner, name, nfeXml(), null).andExpect(status().isBadRequest());
        }

        assertThat(filesOf(owner)).isEmpty();
        assertThat(stagingFiles()).isEmpty();
        mvc.perform(as(owner, get("/api/v1/documents"))).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void downloadReturnsTheOriginalAsAnAttachmentAndIsAudited() throws Exception {
        Session owner = register("Download");
        byte[] content = nfeXml();
        String body = upload(owner, "conferência nº 1.xml", content, null).andReturn().getResponse()
                .getContentAsString();
        String id = JsonPath.read(body, "$.id");

        var response = mvc.perform(as(owner, get("/api/v1/documents/" + id + "/content")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/xml"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse();

        assertThat(response.getContentAsByteArray()).isEqualTo(content);
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment;")
                .contains("filename*=UTF-8''confer%C3%AAncia%20n%C2%BA%201.xml");
        assertThat(auditCount(id, "DOCUMENT_DOWNLOADED")).isEqualTo(1);
    }

    @Test
    void listFiltersByStatusTypeAndPeriodWithPagination() throws Exception {
        Session owner = register("Filtros");
        uploadOk(owner, nfeXml());
        uploadOk(owner, nfeXml());
        upload(owner, "danfe.pdf", "%PDF-1.7\nx".getBytes(StandardCharsets.UTF_8), null)
                .andExpect(status().isAccepted());
        String today = LocalDate.now(ZoneId.of("America/Sao_Paulo")).toString();
        String tomorrow = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(1).toString();

        expectTotal(owner, "", 3);
        expectTotal(owner, "?type=NFE", 2);
        expectTotal(owner, "?status=QUEUED&type=DANFE_PDF", 1);
        expectTotal(owner, "?status=PROCESSED", 0);
        expectTotal(owner, "?from=" + today + "&to=" + today, 3);
        expectTotal(owner, "?from=" + tomorrow, 0);
        expectTotal(owner, "?companyId=" + companyIdOf(owner), 0);
        mvc.perform(as(owner, get("/api/v1/documents?size=2&page=1&sort=inexistente")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(as(owner, get("/api/v1/documents?from=" + tomorrow + "&to=" + today)))
                .andExpect(status().isBadRequest());
        mvc.perform(as(owner, get("/api/v1/documents?status=OUTRO"))).andExpect(status().isBadRequest());
    }

    @Test
    void unknownSortFieldOnOtherListsIsABadRequest() throws Exception {
        Session owner = register("Ordenação");

        mvc.perform(as(owner, get("/api/v1/companies?sort=inexistente"))).andExpect(status().isBadRequest());
        mvc.perform(as(owner, get("/api/v1/invitations?sort=inexistente"))).andExpect(status().isBadRequest());
        mvc.perform(as(owner, get("/api/v1/members?sort=inexistente"))).andExpect(status().isOk());
    }

    private void expectTotal(Session session, String query, int total) throws Exception {
        mvc.perform(as(session, get("/api/v1/documents" + query)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(total));
    }

    private int auditCount(String documentId, String action) {
        return jdbc.queryForObject("select count(*) from audit_log where entity_id = ?::uuid and action = ?",
                Integer.class, documentId, action);
    }

    private static List<Path> filesOf(Session session) throws IOException {
        Path folder = STORAGE_ROOT.resolve(session.organizationId());
        if (!Files.exists(folder)) {
            return List.of();
        }
        try (var files = Files.list(folder)) {
            return files.toList();
        }
    }

    private static List<Path> stagingFiles() throws IOException {
        try (var files = Files.list(STORAGE_ROOT.resolve(".staging"))) {
            return files.toList();
        }
    }

    /**
     * O relógio do sistema anda em degraus: duas mudanças rápidas podem ter o mesmo horário. A ordem
     * do histórico é a de gravação, e não a do horário nem a do id.
     */
    @Test
    void historyKeepsTheOrderOfChangesMadeAtTheSameInstant() throws Exception {
        Session owner = register("Mesmo Instante");
        String id = uploadOk(owner, nfeXml());
        String instant = "2030-01-01T00:00:00Z";
        for (String[] change : new String[][] {
                {"ffffffff-0000-7000-8000-", "PROCESSING"}, {"00000000-0000-7000-8000-", "PROCESSED"}}) {
            jdbc.update("""
                    INSERT INTO document_status_history (id, organization_id, document_id, to_status, occurred_at,
                        created_at, updated_at)
                    VALUES (?::uuid, ?::uuid, ?::uuid, ?, ?::timestamptz, now(), now())
                    """, change[0] + id.substring(24), owner.organizationId(), id, change[1], instant);
        }

        mvc.perform(as(owner, get("/api/v1/documents/" + id + "/history")))
                .andExpect(jsonPath("$.content[*].toStatus", contains("QUEUED", "PROCESSING", "PROCESSED")));
    }

}
