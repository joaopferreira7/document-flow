package com.documentflow.shared.logging;

import com.documentflow.shared.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/** Coloca a organização do token nos logs, depois da autenticação. */
public class OrganizationMdcFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = "organizationId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        UUID org = TenantContext.currentOrganization();
        if (org != null) {
            MDC.put(MDC_KEY, org.toString());
        }
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }
}
