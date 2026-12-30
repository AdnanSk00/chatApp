package com.chatapp.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.chatapp.dto.MessageResponse;
import com.chatapp.entity.User;
import com.chatapp.repository.MessageRepository;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtService;
import com.chatapp.service.MessageService;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnableAutoConfiguration(exclude = {
        DataSourceAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-key-with-at-least-thirty-two-bytes",
        "app.client-url=http://localhost:5173",
        "app.auth-cookie.secure=false",
        "app.time-zone=UTC"
})
class RequestBodySizeLimitTomcatTest {

    @LocalServerPort
    private int port;

    @MockitoBean
    private MessageService messageService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private MessageRepository messageRepository;

    @Test
    void chunkedOversizedLoginIsRejectedAndChunkedLoginWithinLimitIsParsed() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        byte[] oversized = ("{\"email\":\"person@example.com\",\"password\":\"" + "z".repeat(64 * 1024) + "\"}")
                .getBytes(StandardCharsets.UTF_8);

        HttpResponse<String> rejected = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(oversized)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(413, rejected.statusCode());
        assertEquals("{\"message\":\"Request body is too large\"}", rejected.body());
        assertFalse(rejected.body().contains("person@example.com"));

        byte[] valid = "{\"email\":\"person@example.com\",\"password\":\"wrong\"}".getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> parsed = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(valid)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(400, parsed.statusCode());
    }

    @Test
    void chunkedOversizedMessageSendIsRejected() throws Exception {
        User user = new User();
        user.setId(42);
        user.setFullName("Taylor Person");
        user.setEmail("person@example.com");
        user.setPassword("hash");
        when(jwtService.verify("valid-token")).thenReturn(42);
        when(userRepository.findById(42)).thenReturn(Optional.of(user));
        when(messageService.sendTextMessage(any(), any(), any()))
                .thenReturn(new MessageResponse(1, 42, 2, "hi", null, null, null));

        byte[] oversized = new byte[11 * 1024 * 1024 + 1];
        Arrays.fill(oversized, (byte) 'm');
        HttpResponse<String> rejected = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/messages/send/2"))
                        .header("Content-Type", "application/json")
                        .header("Cookie", "jwt=valid-token")
                        .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(oversized)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(413, rejected.statusCode());
        assertEquals("{\"message\":\"Request body is too large\"}", rejected.body());
    }
}
