package com.chatapp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chatapp.exception.ApiException;
import com.cloudinary.Cloudinary;
import com.cloudinary.Uploader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpStatus;

class CloudinaryImageUploadServiceTest {

    private static final byte[] PNG_BYTES = new byte[] {
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    };
    private static final byte[] JPEG_BYTES = new byte[] {
        (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10
    };
    private static final byte[] GIF89A_BYTES = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] GIF87A_BYTES = "GIF87a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] WEBP_BYTES = new byte[] {
        'R', 'I', 'F', 'F', 0x10, 0x00, 0x00, 0x00, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '
    };
    private static final byte[] BMP_BYTES = new byte[] { 'B', 'M', 0x00, 0x00, 0x00, 0x00 };
    private static final byte[] SVG_BYTES = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".getBytes(StandardCharsets.UTF_8);

    private static String dataUri(String mime, byte[] bytes) {
        return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void springUsesTheConfiguredConstructor() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                "test-cloudinary",
                Map.of(
                        "CLOUDINARY_CLOUD_NAME", "test-cloud",
                        "CLOUDINARY_API_KEY", "test-api-key",
                        "CLOUDINARY_API_SECRET", "test-api-secret")));
        context.register(CloudinaryImageUploadService.class);
        try {
            context.refresh();

            assertEquals(
                    CloudinaryImageUploadService.class,
                    context.getBean(ImageUploadService.class).getClass());
        } finally {
            context.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void acceptsAllFourValidImageSignaturesAndRestrictsCloudinaryAllowedFormats() throws Exception {
        Cloudinary cloudinary = mock(Cloudinary.class);
        Uploader uploader = mock(Uploader.class);
        when(cloudinary.uploader()).thenReturn(uploader);
        when(uploader.upload(any(), anyMap()))
                .thenReturn(Map.of("secure_url", "https://res.cloudinary.com/demo/image/upload/picture.png"));

        CloudinaryImageUploadService uploadService = new CloudinaryImageUploadService(cloudinary, true);

        for (String validUri : List.of(
                dataUri("image/png", PNG_BYTES),
                dataUri("image/jpeg", JPEG_BYTES),
                dataUri("image/gif", GIF89A_BYTES),
                dataUri("image/gif", GIF87A_BYTES),
                dataUri("image/webp", WEBP_BYTES))) {
            assertEquals(
                    "https://res.cloudinary.com/demo/image/upload/picture.png",
                    uploadService.uploadImage(validUri));
        }

        ArgumentCaptor<Map<String, Object>> optionsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(uploader).upload(eq(dataUri("image/png", PNG_BYTES)), optionsCaptor.capture());
        assertEquals(List.of("jpg", "png", "gif", "webp"), optionsCaptor.getValue().get("allowed_formats"));
    }

    @Test
    void reportsMissingCloudinaryConfigurationWithoutCallingCloudinary() {
        CloudinaryImageUploadService uploadService = new CloudinaryImageUploadService(null, false);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> uploadService.uploadImage(dataUri("image/png", PNG_BYTES)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatus());
        assertEquals("Image uploads are not configured.", exception.getMessage());
    }

    @Test
    void hidesCloudinaryErrorsFromTheApiResponse() throws Exception {
        Cloudinary cloudinary = mock(Cloudinary.class);
        Uploader uploader = mock(Uploader.class);
        when(cloudinary.uploader()).thenReturn(uploader);
        String pngUri = dataUri("image/png", PNG_BYTES);
        when(uploader.upload(eq(pngUri), anyMap()))
                .thenThrow(new IllegalStateException("private SDK detail"));

        CloudinaryImageUploadService uploadService = new CloudinaryImageUploadService(cloudinary, true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> uploadService.uploadImage(pngUri));

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatus());
        assertEquals("Image upload failed.", exception.getMessage());
    }

    @Test
    void rejectsRemoteUrlsLocalPathsUnsupportedFormatsAndSpoofedSignatures() throws Exception {
        Cloudinary cloudinary = mock(Cloudinary.class);
        Uploader uploader = mock(Uploader.class);
        when(cloudinary.uploader()).thenReturn(uploader);
        CloudinaryImageUploadService uploadService = new CloudinaryImageUploadService(cloudinary, true);

        for (String invalidInput : List.of(
                "https://example.com/image.png",
                "/etc/passwd",
                "C:\\Windows\\win.ini",
                dataUri("image/svg+xml", SVG_BYTES),
                dataUri("image/bmp", BMP_BYTES),
                dataUri("text/plain", "hello".getBytes(StandardCharsets.UTF_8)),
                "data:image/png,not-base64",
                dataUri("image/png", SVG_BYTES),
                dataUri("image/jpeg", BMP_BYTES),
                dataUri("image/webp", PNG_BYTES),
                dataUri("image/gif", JPEG_BYTES),
                dataUri("image/png", new byte[] { 0x01, 0x02 }),
                dataUri("image/webp", new byte[] { 'R', 'I', 'F', 'F', 0x00, 0x00 }))) {
            ApiException exception = assertThrows(
                    ApiException.class,
                    () -> uploadService.uploadImage(invalidInput));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        }
        verify(uploader, never()).upload(any(), anyMap());
    }

    @Test
    void rejectsMalformedBase64EmptyDataAndEnforcesChatAndProfileSizeLimits() throws Exception {
        Cloudinary cloudinary = mock(Cloudinary.class);
        Uploader uploader = mock(Uploader.class);
        when(cloudinary.uploader()).thenReturn(uploader);
        when(uploader.upload(any(), anyMap()))
                .thenReturn(Map.of("secure_url", "https://res.cloudinary.com/demo/image/upload/ok.png"));
        CloudinaryImageUploadService uploadService = new CloudinaryImageUploadService(cloudinary, true);

        ApiException empty = assertThrows(ApiException.class, () -> uploadService.uploadImage("data:image/png;base64,"));
        assertEquals(HttpStatus.BAD_REQUEST, empty.getStatus());

        ApiException malformed = assertThrows(
                ApiException.class,
                () -> uploadService.uploadImage("data:image/jpeg;base64,!!!not-base64!!!"));
        assertEquals(HttpStatus.BAD_REQUEST, malformed.getStatus());

        byte[] threeMbPng = new byte[3 * 1024 * 1024];
        System.arraycopy(PNG_BYTES, 0, threeMbPng, 0, PNG_BYTES.length);
        String threeMbUri = dataUri("image/png", threeMbPng);

        // 3 MB is rejected for profile pictures (2 MB limit) but accepted for chat images (7 MB limit)
        ApiException oversizedProfile = assertThrows(
                ApiException.class,
                () -> uploadService.uploadProfileImage(threeMbUri));
        assertEquals(HttpStatus.BAD_REQUEST, oversizedProfile.getStatus());
        assertEquals("Image size exceeds the 2 MB limit.", oversizedProfile.getMessage());

        assertEquals(
                "https://res.cloudinary.com/demo/image/upload/ok.png",
                uploadService.uploadImage(threeMbUri));

        byte[] oversizedChat = new byte[CloudinaryImageUploadService.MAX_IMAGE_BYTES + 1];
        System.arraycopy(WEBP_BYTES, 0, oversizedChat, 0, WEBP_BYTES.length);
        String oversizedChatUri = dataUri("image/webp", oversizedChat);
        ApiException chatTooLarge = assertThrows(
                ApiException.class,
                () -> uploadService.uploadImage(oversizedChatUri));
        assertEquals(HttpStatus.BAD_REQUEST, chatTooLarge.getStatus());
        assertEquals("Image size exceeds the 7 MB limit.", chatTooLarge.getMessage());
    }
}
