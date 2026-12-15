package com.documentflow.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * Servidor de verdade: os limites de multipart do Tomcat não passam pelo MockMvc.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UploadOverHttpIT {

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private String token;

    @BeforeAll
    void registerOwner() throws Exception {
        String body = """
                {"organizationName": "HTTP real", "fullName": "Dona", "email": "http-%s@exemplo.com.br",
                 "password": "senha-de-teste-123", "company": {"taxId": "11222333000181", "legalName": "HTTP Ltda"}}
                """.formatted(UUID.randomUUID());
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(url("/api/v1/auth/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        token = JsonPath.read(response.body(), "$.accessToken");
    }

    @Test
    void anOrdinaryUploadAboveOneMegabyteIsAccepted() throws Exception {
        byte[] pdf = new byte[3 * 1024 * 1024];
        System.arraycopy("%PDF-1.7\n".getBytes(StandardCharsets.UTF_8), 0, pdf, 0, 9);

        HttpResponse<String> response = upload("danfe.pdf", pdf);

        assertThat(response.statusCode()).isEqualTo(202);
    }

    @Test
    void aFileAboveTheServerLimitGets413WithAProblemDetail() throws Exception {
        for (int megabytes : new int[] {11, 20}) {
            HttpResponse<String> response = upload("enorme.pdf", new byte[megabytes * 1024 * 1024]);

            assertThat(response.statusCode()).as("%d MB", megabytes).isEqualTo(413);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("problem+json");
            assertThat(response.body()).contains("correlationId");
        }
    }

    @Test
    void aPathInTheFileNameIsNeverAccepted() throws Exception {
        HttpResponse<String> response = upload("../../nota.xml",
                "<nfeProc/>".getBytes(StandardCharsets.UTF_8));

        assertThat(response.statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> upload(String filename, byte[] content) throws Exception {
        String boundary = "limite-" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return http.send(HttpRequest.newBuilder(url("/api/v1/documents"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI url(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
