package com.legacy.security.filter;

import org.springframework.stereotype.Component;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

@Component
public class RequestAuditFilter implements Filter {

    public static final String AUDIT_HEADER = "X-Audit-Source";
    public static final String AUDIT_VALUE = "legacy-security-portal";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (response instanceof HttpServletResponse) {
            ((HttpServletResponse) response).setHeader(AUDIT_HEADER, AUDIT_VALUE);
        }
        chain.doFilter(request, response);
    }
}
