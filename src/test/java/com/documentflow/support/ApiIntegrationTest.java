package com.documentflow.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.TestcontainersConfiguration;
import com.documentflow.processing.worker.JobWorker;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base dos testes de API: aplicação inteira, Postgres e RabbitMQ reais (Testcontainers). */
@SpringBootTest(properties = "documentflow.scheduling.enabled=false")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class ApiIntegrationTest {

    protected static final String PASSWORD = "senha-de-teste-123";
    protected static final String CNPJ = "11222333000181";
    protected static final String CNPJ_ALPHANUMERIC = "12ABC34501DE35";

    @Autowired
    protected MockMvc mvc;
    /**
     * Para preparar e conferir dados por fora da aplicação. Usa o superusuário do banco, que não passa
     * pelas políticas de linha; a aplicação continua ligada com o usuário dela.
     */
    protected JdbcClient jdbc;

    private DriverManagerDataSource administrator;

    @Autowired
    void connectAsAdministrator(PostgreSQLContainer postgres) {
        administrator = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = JdbcClient.create(administrator);
    }

    /** Vários comandos do administrador numa conexão só; desfaz tudo se um falhar. */
    protected void inOneTransaction(List<String> statements) {
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(administrator));
        tx.executeWithoutResult(status -> statements.forEach(statement -> jdbc.sql(statement).update()));
    }
    @Autowired
    protected JobWorker worker;

    /** Sessão de um usuário numa organização, como o cliente da API a guardaria. */
    public record Session(String accessToken, String refreshToken, String organizationId, String email) {
        public String role() {
            return claim("role");
        }

        public String userId() {
            return claim("sub");
        }

        private String claim(String name) {
            String payload = new String(Base64.getUrlDecoder().decode(accessToken.split("\\.")[1]),
                    StandardCharsets.UTF_8);
            return JsonPath.read(payload, "$." + name);
        }
    }

    protected static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com.br";
    }

    protected Session register(String organizationName) throws Exception {
        return register(organizationName, uniqueEmail("dono"), CNPJ);
    }

    protected Session register(String organizationName, String email, String taxId) throws Exception {
        String body = """
                {"organizationName": "%s", "fullName": "Pessoa Dona", "email": "%s", "password": "%s",
                 "company": {"taxId": "%s", "legalName": "%s Ltda"}}
                """.formatted(organizationName, email, PASSWORD, taxId, organizationName);
        return session(mvc.perform(json(post("/api/v1/auth/register"), body)).andExpect(status().isCreated()), email);
    }

    protected ResultActions login(String email, String password) throws Exception {
        return mvc.perform(json(post("/api/v1/auth/login"),
                "{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, password)));
    }

    protected Session loginOk(String email) throws Exception {
        return session(login(email, PASSWORD).andExpect(status().isOk()), email);
    }

    protected ResultActions refresh(String refreshToken) throws Exception {
        return mvc.perform(json(post("/api/v1/auth/refresh"), "{\"refreshToken\": \"%s\"}".formatted(refreshToken)));
    }

    /** Convida, aceita e devolve a sessão do novo membro. */
    protected Session addMember(Session manager, String role) throws Exception {
        String email = uniqueEmail(role.toLowerCase());
        String token = createInvitation(manager, email, role);
        return session(mvc.perform(json(post("/api/v1/invitations/accept"),
                "{\"token\": \"%s\", \"fullName\": \"Pessoa %s\", \"password\": \"%s\"}".formatted(token, role, PASSWORD)))
                .andExpect(status().isOk()), email);
    }

    protected String createInvitation(Session manager, String email, String role) throws Exception {
        String body = mvc.perform(json(as(manager, post("/api/v1/invitations")),
                        "{\"email\": \"%s\", \"role\": \"%s\"}".formatted(email, role)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    protected String companyIdOf(Session session) throws Exception {
        return firstIdIn(session, "/api/v1/companies");
    }

    /** Id do primeiro registro de uma listagem. */
    protected String firstIdIn(Session session, String url) throws Exception {
        String body = mvc.perform(as(session, get(url))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.content[0].id");
    }

    protected String membershipIdOf(Session manager, String email) throws Exception {
        String body = mvc.perform(as(manager, get("/api/v1/members?size=100"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$.content[?(@.email == '%s')].id".formatted(email));
        return ids.getFirst();
    }

    protected ResultActions upload(Session session, String filename, byte[] content, String csvType) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/documents")
                .file(new MockMultipartFile("file", filename, "application/octet-stream", content));
        request.header("Authorization", "Bearer " + session.accessToken());
        if (csvType != null) {
            request.param("type", csvType);
        }
        return mvc.perform(request);
    }

    /** Envia e devolve o id do documento criado. */
    protected String uploadOk(Session session, byte[] content) throws Exception {
        String body = upload(session, "nota.xml", content, null).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    /** Executa agora o job de importação pendente do documento, sem passar pela fila, e o de vinculação. */
    protected void process(String documentId) {
        ingest(documentId);
        relink(documentId);
    }

    /** Só a importação: os registros ficam gravados, ainda sem os vínculos. */
    protected void ingest(String documentId) {
        worker.execute(pendingJobs(documentId, "INGESTION").getFirst());
    }

    /** Executa os jobs de vinculação que a importação do documento deixou pendentes, e a conferência. */
    protected void relink(String documentId) {
        pendingJobs(documentId, "RECONCILIATION").forEach(worker::execute);
        runConference("(SELECT organization_id FROM document WHERE id = :id)", UUID.fromString(documentId));
    }

    /** Executa a conferência que a organização está esperando. */
    protected void confer(Session session) {
        runConference(":id", UUID.fromString(session.organizationId()));
    }

    private void runConference(String organization, UUID id) {
        jdbc.sql("SELECT id FROM processing_job WHERE job_type = 'RECONCILIATION' AND document_id IS NULL"
                        + " AND status = 'PENDING' AND organization_id = " + organization + " ORDER BY created_at")
                .param("id", id).query(UUID.class).list()
                .forEach(worker::execute);
    }

    private List<UUID> pendingJobs(String documentId, String type) {
        return jdbc.sql("""
                        SELECT id FROM processing_job
                        WHERE document_id = :id AND job_type = :type AND status = 'PENDING' ORDER BY created_at""")
                .param("id", UUID.fromString(documentId)).param("type", type).query(UUID.class).list();
    }

    /** Envia, processa e devolve o id do documento, seja qual for o resultado. */
    protected String uploadAndProcess(Session session, byte[] content) throws Exception {
        String documentId = uploadOk(session, content);
        process(documentId);
        return documentId;
    }

    /** NF-e válida para a empresa {@link #CNPJ}. Cada marcador dá uma nota (e um arquivo) diferente. */
    protected static byte[] nfeXml(String marker) {
        return new NfeXml().number(1 + Math.floorMod(marker.hashCode(), 999_999_999)).comment(marker).bytes();
    }

    protected static byte[] nfeXml() {
        return nfeXml(UUID.randomUUID().toString());
    }

    protected static MockHttpServletRequestBuilder as(Session session, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + session.accessToken());
    }

    protected static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    protected static MockHttpServletRequestBuilder patchJson(String url, String body) {
        return json(patch(url), body);
    }

    protected static Session session(ResultActions result, String email) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        return new Session(JsonPath.read(body, "$.accessToken"), JsonPath.read(body, "$.refreshToken"),
                JsonPath.read(body, "$.organization.id"), email);
    }
}
