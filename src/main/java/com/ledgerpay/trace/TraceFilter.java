package com.ledgerpay.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Starts a trace for requests that send "X-Trace: true", and always cleans it up. */
@Component
public class TraceFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Trace";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!"true".equalsIgnoreCase(request.getHeader(HEADER))) {
            chain.doFilter(request, response);
            return;
        }
        Trace.start();
        Trace.step(Trace.Stage.REQUEST, request.getMethod() + " " + request.getRequestURI(), "Request received");
        try {
            chain.doFilter(request, response);
        } finally {
            Trace.stop(); // threads are pooled: never leak one request's trace into the next
        }
    }
}
