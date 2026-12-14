package com.documentflow.shared.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void generatesAnIdWhenTheClientSendsNone() throws Exception {
        var response = run(new MockHttpServletRequest(), new AtomicReference<>());

        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).matches("[0-9a-f-]{36}");
    }

    @Test
    void keepsAValidIdFromTheClientAndExposesItToTheLogsDuringTheRequest() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER, "pedido-4471-abc");
        var seenInLogs = new AtomicReference<String>();

        var response = run(request, seenInLogs);

        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo("pedido-4471-abc");
        assertThat(seenInLogs.get()).isEqualTo("pedido-4471-abc");
    }

    @Test
    void replacesAnIdThatCouldForgeLogLines() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER, "abc\n2026-12-14 ERROR falso");

        var response = run(request, new AtomicReference<>());

        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).doesNotContain("\n").matches("[0-9a-f-]{36}");
    }

    @Test
    void clearsTheLogContextAfterTheRequest() throws Exception {
        run(new MockHttpServletRequest(), new AtomicReference<>());

        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    private MockHttpServletResponse run(MockHttpServletRequest request, AtomicReference<String> seenInLogs)
            throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> seenInLogs.set(MDC.get(CorrelationIdFilter.MDC_KEY)));
        return response;
    }
}
