package com.documentflow.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.reconciliation.application.DailyConference;
import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.MutableClock;
import com.documentflow.support.NfeXml;
import com.documentflow.support.PdfFiles;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;

/** O DANFE em PDF: a chave lida, a ligação com a nota e a divergência quando o XML não vem. */
@Import(MutableClock.Configuration.class)
class DanfeIT extends ApiIntegrationTest {

    @Autowired
    private MutableClock clock;
    @Autowired
    private DailyConference dailyConference;

    private Session owner;
    private String companyId;

    @BeforeEach
    void start() throws Exception {
        clock.reset();
        owner = register("DANFE");
        companyId = companyIdOf(owner);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void aDanfeSentAfterTheXmlIsAssociatedWithTheInvoice() throws Exception {
        NfeXml nfe = new NfeXml();
        String xml = uploadAndProcess(owner, nfe.bytes());

        String danfe = sendDanfe(owner, nfe.key());

        document(owner, danfe)
                .andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.relatedAccessKey").value(nfe.key()))
                .andExpect(jsonPath("$.companyId").value(companyId));
        assertThat(documentsOfKey(owner, nfe.key())).containsExactlyInAnyOrder(xml, danfe);
    }

    @Test
    void anXmlSentAfterTheDanfeGivesItTheCompany() throws Exception {
        NfeXml nfe = new NfeXml();
        String danfe = sendDanfe(owner, nfe.key());
        document(owner, danfe).andExpect(jsonPath("$.companyId").value(nullValue()));

        uploadAndProcess(owner, nfe.bytes());

        document(owner, danfe).andExpect(jsonPath("$.companyId").value(companyId));
    }

    @Test
    void aPdfWithoutAKeyIsRejectedWithTheReason() throws Exception {
        String documentId = uploadPdf(owner, PdfFiles.pages(List.of("um boleto qualquer")));

        process(documentId);

        document(owner, documentId).andExpect(jsonPath("$.status").value("REJECTED"));
        mvc.perform(as(owner, get("/api/v1/documents/" + documentId + "/issues")))
                .andExpect(jsonPath("$.content[0].code").value("DANFE_NO_ACCESS_KEY"));
    }

    @Test
    void aBrokenPdfIsRejectedWithoutRetries() throws Exception {
        String documentId = uploadPdf(owner, "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8));

        process(documentId);

        document(owner, documentId).andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void aDanfeWhoseXmlNeverArrivesBecomesAFindingTheNextDayAndTheXmlClosesIt() throws Exception {
        NfeXml nfe = new NfeXml();
        String danfe = sendDanfe(owner, nfe.key());
        assertThat(findings(owner, "OPEN")).isEmpty();

        // uma organização que só mandou DANFE também entra na conferência diária
        nextDay();

        assertThat(findings(owner, "OPEN")).containsExactly("DANFE_WITHOUT_XML");
        mvc.perform(as(owner, get("/api/v1/findings?status=OPEN")))
                .andExpect(jsonPath("$.content[0].severity").value("LOW"))
                .andExpect(jsonPath("$.content[0].documentId").value(danfe))
                .andExpect(jsonPath("$.content[0].details.accessKey").value(nfe.key()));

        uploadAndProcess(owner, nfe.bytes());

        assertThat(findings(owner, "OPEN")).doesNotContain("DANFE_WITHOUT_XML");
        assertThat(findings(owner, "RESOLVED")).contains("DANFE_WITHOUT_XML");
    }

    /** Critério 4 do MVP: reprocessar não duplica nem apaga o que o usuário decidiu. */
    @Test
    void reprocessingADanfeKeepsTheDecisionOfTheUser() throws Exception {
        String danfe = sendDanfe(owner, new NfeXml().key());
        nextDay();
        String found = mvc.perform(as(owner, get("/api/v1/findings?status=OPEN"))).andReturn().getResponse()
                .getContentAsString();
        mvc.perform(as(owner, json(post("/api/v1/findings/" + JsonPath.read(found, "$.content[0].id")
                        + "/acknowledge"), "{\"version\": %d}".formatted(
                                JsonPath.<Integer>read(found, "$.content[0].version")))))
                .andExpect(status().isOk());

        mvc.perform(as(owner, post("/api/v1/documents/" + danfe + "/reprocess"))).andExpect(status().isAccepted());
        // uma conferência com o documento na fila não pode encerrar a divergência
        dailyConference.run();
        confer(owner);
        assertThat(findings(owner, "ACKNOWLEDGED")).containsExactly("DANFE_WITHOUT_XML");
        process(danfe);

        assertThat(findings(owner, "ACKNOWLEDGED")).containsExactly("DANFE_WITHOUT_XML");
        assertThat(findings(owner, "OPEN")).isEmpty();
    }

    @Test
    void theXmlOfAnotherOrganizationIsNotTheXmlOfThisDanfe() throws Exception {
        Session other = register("Outra Organização");
        NfeXml nfe = new NfeXml();
        uploadAndProcess(other, nfe.bytes());

        String danfe = sendDanfe(owner, nfe.key());
        nextDay();

        document(owner, danfe).andExpect(jsonPath("$.companyId").value(nullValue()));
        assertThat(findings(owner, "OPEN")).containsExactly("DANFE_WITHOUT_XML");
        assertThat(documentsOfKey(owner, nfe.key())).containsExactly(danfe);
        assertThat(findings(other, "OPEN")).doesNotContain("DANFE_WITHOUT_XML");
    }

    private void nextDay() {
        clock.advance(Duration.ofDays(1));
        dailyConference.run();
        confer(owner);
    }

    private String uploadPdf(Session session, byte[] pdf) throws Exception {
        String body = upload(session, "danfe.pdf", pdf, null).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private String sendDanfe(Session session, String accessKey) throws Exception {
        String documentId = uploadPdf(session, PdfFiles.danfe(accessKey));
        process(documentId);
        return documentId;
    }

    private ResultActions document(Session session, String documentId) throws Exception {
        return mvc.perform(as(session, get("/api/v1/documents/" + documentId))).andExpect(status().isOk());
    }

    private List<String> documentsOfKey(Session session, String accessKey) throws Exception {
        return JsonPath.read(mvc.perform(as(session, get("/api/v1/documents?accessKey=" + accessKey)))
                .andReturn().getResponse().getContentAsString(), "$.content[*].id");
    }

    private List<String> findings(Session session, String situation) throws Exception {
        return JsonPath.read(mvc.perform(as(session, get("/api/v1/findings?size=100&status=" + situation)))
                .andReturn().getResponse().getContentAsString(), "$.content[*].ruleCode");
    }
}
