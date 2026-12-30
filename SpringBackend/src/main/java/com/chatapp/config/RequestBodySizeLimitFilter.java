package com.chatapp.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.server.RequestPath;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Enforces endpoint-specific request-body limits before Spring MVC reads the body.
 * Unknown-length bodies are read up to limit + 1 bytes and then replayed, so an
 * overflow cannot be turned into HTTP 400 by message conversion and unread
 * trailing bytes cannot hide an oversized body.
 */
public class RequestBodySizeLimitFilter extends OncePerRequestFilter {

    static final int LOGIN_SIGNUP_LIMIT_BYTES = 64 * 1024;
    static final int PROFILE_LIMIT_BYTES = 3 * 1024 * 1024;
    static final int MESSAGE_SEND_LIMIT_BYTES = 11 * 1024 * 1024;
    static final String PAYLOAD_TOO_LARGE_MESSAGE = "Request body is too large";

    private static final PathPatternParser PATH_PATTERN_PARSER = PathPatternParser.defaultInstance;

    private final ObjectMapper objectMapper;
    private final List<LimitedEndpoint> endpoints;

    public RequestBodySizeLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.endpoints = List.of(
                endpoint(HttpMethod.POST, "/api/auth/login", LOGIN_SIGNUP_LIMIT_BYTES),
                endpoint(HttpMethod.POST, "/api/auth/signup", LOGIN_SIGNUP_LIMIT_BYTES),
                endpoint(HttpMethod.PUT, "/api/auth/update-profile", PROFILE_LIMIT_BYTES),
                endpoint(HttpMethod.POST, "/api/messages/send/{id}", MESSAGE_SEND_LIMIT_BYTES));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Integer limit = limitFor(request);
        if (limit == null) {
            filterChain.doFilter(request, response);
            return;
        }

        long declaredLength = request.getContentLengthLong();
        if (declaredLength > limit) {
            reject(response);
            return;
        }

        byte[] body = readAtMost(request, limit + 1);
        if (body.length > limit) {
            reject(response);
            return;
        }

        filterChain.doFilter(new CachedBodyRequest(request, body), response);
    }

    private Integer limitFor(HttpServletRequest request) {
        RequestPath path;
        try {
            path = ServletRequestPathUtils.parse(request);
        } catch (RuntimeException exception) {
            return null;
        }
        for (LimitedEndpoint endpoint : endpoints) {
            if (endpoint.method.matches(request.getMethod())
                    && (endpoint.pattern.matches(path.pathWithinApplication())
                    || endpoint.trailingSlashPattern.matches(path.pathWithinApplication()))) {
                return endpoint.limitBytes;
            }
        }
        return null;
    }

    private static byte[] readAtMost(HttpServletRequest request, int maxBytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(Math.min(maxBytes, 8192));
        byte[] chunk = new byte[8192];
        ServletInputStream input = request.getInputStream();
        while (buffer.size() < maxBytes) {
            int toRead = Math.min(chunk.length, maxBytes - buffer.size());
            int read = input.read(chunk, 0, toRead);
            if (read < 0) {
                break;
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private void reject(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), Map.of("message", PAYLOAD_TOO_LARGE_MESSAGE));
    }

    private static PathPattern parse(String pattern) {
        return PATH_PATTERN_PARSER.parse(pattern);
    }

    private static LimitedEndpoint endpoint(HttpMethod method, String pattern, int limitBytes) {
        return new LimitedEndpoint(method, parse(pattern), parse(pattern + "/"), limitBytes);
    }

    private record LimitedEndpoint(
            HttpMethod method,
            PathPattern pattern,
            PathPattern trailingSlashPattern,
            int limitBytes) {
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            return new CachedBodyServletInputStream(body);
        }

        @Override
        public BufferedReader getReader() {
            Charset charset = StandardCharsets.UTF_8;
            String encoding = getCharacterEncoding();
            if (encoding != null) {
                try {
                    charset = Charset.forName(encoding);
                } catch (RuntimeException exception) {
                    charset = StandardCharsets.UTF_8;
                }
            }
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }

    private static final class CachedBodyServletInputStream extends ServletInputStream {

        private final ByteArrayInputStream input;

        private CachedBodyServletInputStream(byte[] body) {
            this.input = new ByteArrayInputStream(body);
        }

        @Override
        public int read() {
            return input.read();
        }

        @Override
        public int read(byte[] bytes, int offset, int length) {
            return input.read(bytes, offset, length);
        }

        @Override
        public boolean isFinished() {
            return input.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            throw new UnsupportedOperationException("Async request body reads are not supported");
        }
    }
}
