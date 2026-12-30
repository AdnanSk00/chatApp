package com.chatapp.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestBodySizeLimitFilterTest {

    private final RequestBodySizeLimitFilter filter = new RequestBodySizeLimitFilter(new ObjectMapper());

    @Test
    void rejectsUnknownLengthBodyThatExceedsTheLimitWithoutReadingPastLimitPlusOne() throws Exception {
        byte[] body = bytes(RequestBodySizeLimitFilter.LOGIN_SIGNUP_LIMIT_BYTES + 50);
        CountingRequest request = new CountingRequest("POST", "/api/auth/login", body, -1);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> continued.set(true));

        assertFalse(continued.get());
        assertEquals(413, response.getStatus());
        assertEquals("{\"message\":\"Request body is too large\"}", response.getContentAsString());
        assertEquals(RequestBodySizeLimitFilter.LOGIN_SIGNUP_LIMIT_BYTES + 1, request.bytesRead.get());
    }

    @Test
    void rejectsMisleadingContentLengthWhenActualStreamExceedsTheLimit() throws Exception {
        byte[] body = bytes(RequestBodySizeLimitFilter.LOGIN_SIGNUP_LIMIT_BYTES + 8);
        CountingRequest request = new CountingRequest("POST", "/api/auth/signup", body, 16);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> continued.set(true));

        assertFalse(continued.get());
        assertEquals(413, response.getStatus());
        assertTrue(request.bytesRead.get() <= RequestBodySizeLimitFilter.LOGIN_SIGNUP_LIMIT_BYTES + 1);
    }

    @Test
    void rejectsDeclaredContentLengthAboveTheLimitWithoutReadingTheBody() throws Exception {
        CountingRequest request = new CountingRequest(
                "PUT",
                "/api/auth/update-profile",
                bytes(32),
                RequestBodySizeLimitFilter.PROFILE_LIMIT_BYTES + 1L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            throw new AssertionError("oversized declared body must not continue");
        });

        assertEquals(413, response.getStatus());
        assertEquals(0, request.bytesRead.get());
    }

    @Test
    void replaysABodyWithinTheLimitIncludingTrailingWhitespace() throws Exception {
        byte[] body = "{\"email\":\"a@example.com\"}   ".getBytes(StandardCharsets.UTF_8);
        CountingRequest request = new CountingRequest("POST", "/api/auth/login", body, -1);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<byte[]> replayed = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) ->
                replayed.set(((HttpServletRequest) req).getInputStream().readAllBytes()));

        assertEquals(200, response.getStatus());
        assertArrayEquals(body, replayed.get());
    }

    @Test
    void matchesEncodedPathsMatrixVariablesAndContextPath() throws Exception {
        assertRejected("POST", "/api/auth/%6Cogin", "");
        assertRejected("POST", "/api/auth/login;jsessionid=abc", "");
        assertRejected("POST", "/chat/api/auth/signup", "/chat");
        assertRejected("POST", "/api/messages/send/12;x=1", "");
        assertRejected("PUT", "/api/auth/update-profile/", "");
    }

    @Test
    void doesNotApplyLimitsToOtherEndpointsOrWebSocket() throws Exception {
        byte[] body = bytes(RequestBodySizeLimitFilter.LOGIN_SIGNUP_LIMIT_BYTES + 1);
        for (String[] target : new String[][] {
                {"GET", "/api/auth/login"},
                {"POST", "/api/auth/logout"},
                {"GET", "/api/messages/send/2"},
                {"POST", "/api/messages/2"},
                {"GET", "/ws"},
                {"POST", "/api/users/2/archive"}
        }) {
            CountingRequest request = new CountingRequest(target[0], target[1], body, body.length);
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean continued = new AtomicBoolean();
            filter.doFilter(request, response, (req, res) -> continued.set(true));
            assertTrue(continued.get(), target[0] + " " + target[1]);
            assertEquals(200, response.getStatus());
            assertEquals(0, request.bytesRead.get());
        }
    }

    private void assertRejected(String method, String uri, String contextPath) throws Exception {
        int limit = uri.contains("/messages/send/")
                ? RequestBodySizeLimitFilter.MESSAGE_SEND_LIMIT_BYTES
                : uri.contains("update-profile")
                        ? RequestBodySizeLimitFilter.PROFILE_LIMIT_BYTES
                        : RequestBodySizeLimitFilter.LOGIN_SIGNUP_LIMIT_BYTES;
        CountingRequest request = new CountingRequest(method, uri, bytes(limit + 1), limit + 1L);
        request.setContextPath(contextPath);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            throw new AssertionError("path trick bypassed the limit: " + uri);
        });
        assertEquals(413, response.getStatus(), uri);
    }

    private static byte[] bytes(int size) {
        byte[] body = new byte[size];
        Arrays.fill(body, (byte) 'a');
        return body;
    }

    private static final class CountingRequest extends MockHttpServletRequest {
        private final long declaredLength;
        private final AtomicInteger bytesRead = new AtomicInteger();

        private CountingRequest(String method, String uri, byte[] body, long declaredLength) {
            super(method, uri);
            this.declaredLength = declaredLength;
            setContent(body);
            setContentType("application/json");
        }

        @Override
        public int getContentLength() {
            return (int) declaredLength;
        }

        @Override
        public long getContentLengthLong() {
            return declaredLength;
        }

        @Override
        public ServletInputStream getInputStream() {
            ServletInputStream delegate = super.getInputStream();
            return new ServletInputStream() {
                @Override
                public int read() throws IOException {
                    int value = delegate.read();
                    if (value >= 0) {
                        bytesRead.incrementAndGet();
                    }
                    return value;
                }

                @Override
                public int read(byte[] bytes, int offset, int length) throws IOException {
                    int read = delegate.read(bytes, offset, length);
                    if (read > 0) {
                        bytesRead.addAndGet(read);
                    }
                    return read;
                }

                @Override
                public boolean isFinished() {
                    return delegate.isFinished();
                }

                @Override
                public boolean isReady() {
                    return delegate.isReady();
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    delegate.setReadListener(readListener);
                }
            };
        }
    }
}
