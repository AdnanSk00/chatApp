package com.chatapp.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.chatapp.exception.ApiException;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class CloudinaryImageUploadService implements ImageUploadService {

    static final int MAX_IMAGE_BYTES = 7 * 1024 * 1024;
    static final int MAX_PROFILE_IMAGE_BYTES = 2 * 1024 * 1024;

    private static final String HEADER_PNG = "data:image/png;base64";
    private static final String HEADER_JPEG = "data:image/jpeg;base64";
    private static final String HEADER_WEBP = "data:image/webp;base64";
    private static final String HEADER_GIF = "data:image/gif;base64";

    private static final Set<String> ALLOWED_DATA_URI_HEADERS = Set.of(
            HEADER_PNG,
            HEADER_JPEG,
            HEADER_WEBP,
            HEADER_GIF);

    private static final List<String> ALLOWED_CLOUDINARY_FORMATS = List.of("jpg", "png", "gif", "webp");

    private final Cloudinary cloudinary;
    private final boolean configured;

    @Autowired
    public CloudinaryImageUploadService(
            @Value("${CLOUDINARY_CLOUD_NAME:}") String cloudName,
            @Value("${CLOUDINARY_API_KEY:}") String apiKey,
            @Value("${CLOUDINARY_API_SECRET:}") String apiSecret) {
        configured = !cloudName.isBlank() && !apiKey.isBlank() && !apiSecret.isBlank();
        cloudinary = configured
                ? new Cloudinary(ObjectUtils.asMap(
                        "cloud_name", cloudName,
                        "api_key", apiKey,
                        "api_secret", apiSecret,
                        "secure", true))
                : null;
    }

    CloudinaryImageUploadService(Cloudinary cloudinary, boolean configured) {
        this.cloudinary = cloudinary;
        this.configured = configured;
    }

    @Override
    public String uploadImage(String imageData) {
        return uploadWithLimit(imageData, MAX_IMAGE_BYTES, "7 MB");
    }

    @Override
    public String uploadProfileImage(String imageData) {
        return uploadWithLimit(imageData, MAX_PROFILE_IMAGE_BYTES, "2 MB");
    }

    private String uploadWithLimit(String imageData, int maxBytes, String limitLabel) {
        validateImageData(imageData, maxBytes, limitLabel);
        if (!configured) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Image uploads are not configured.");
        }

        try {
            Map<?, ?> options = ObjectUtils.asMap("allowed_formats", ALLOWED_CLOUDINARY_FORMATS);
            Map<?, ?> result = cloudinary.uploader().upload(imageData, options);
            Object secureUrl = result.get("secure_url");
            if (secureUrl instanceof String url && !url.isBlank()) {
                return url;
            }
        } catch (IOException | RuntimeException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Image upload failed.");
        }
        throw new ApiException(HttpStatus.BAD_GATEWAY, "Image upload failed.");
    }

    private void validateImageData(String imageData, int maxBytes, String limitLabel) {
        if (imageData == null || imageData.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Image is required.");
        }

        int commaIndex = imageData.indexOf(',');
        if (commaIndex <= 0 || commaIndex > 64) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported image format. Allowed formats: PNG, JPEG, WebP, GIF.");
        }

        String header = imageData.substring(0, commaIndex).toLowerCase(Locale.ROOT);
        if (!ALLOWED_DATA_URI_HEADERS.contains(header)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported image format. Allowed formats: PNG, JPEG, WebP, GIF.");
        }

        String base64Payload = imageData.substring(commaIndex + 1);
        if (base64Payload.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid image data.");
        }

        int maxBase64Length = ((maxBytes + 2) / 3) * 4;
        if (base64Payload.length() > maxBase64Length) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Image size exceeds the " + limitLabel + " limit.");
        }

        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(base64Payload);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid image data.");
        }

        if (decoded.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid image data.");
        }
        if (decoded.length > maxBytes) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Image size exceeds the " + limitLabel + " limit.");
        }
        if (!matchesDeclaredSignature(header, decoded)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Image content does not match the declared image format.");
        }
    }

    private boolean matchesDeclaredSignature(String header, byte[] bytes) {
        return switch (header) {
            case HEADER_PNG -> isPng(bytes);
            case HEADER_JPEG -> isJpeg(bytes);
            case HEADER_GIF -> isGif(bytes);
            case HEADER_WEBP -> isWebp(bytes);
            default -> false;
        };
    }

    private boolean isPng(byte[] b) {
        return b.length >= 8
                && (b[0] & 0xFF) == 0x89
                && b[1] == 0x50
                && b[2] == 0x4E
                && b[3] == 0x47
                && b[4] == 0x0D
                && b[5] == 0x0A
                && b[6] == 0x1A
                && b[7] == 0x0A;
    }

    private boolean isJpeg(byte[] b) {
        return b.length >= 3
                && (b[0] & 0xFF) == 0xFF
                && (b[1] & 0xFF) == 0xD8
                && (b[2] & 0xFF) == 0xFF;
    }

    private boolean isGif(byte[] b) {
        return b.length >= 6
                && b[0] == 'G'
                && b[1] == 'I'
                && b[2] == 'F'
                && b[3] == '8'
                && (b[4] == '7' || b[4] == '9')
                && b[5] == 'a';
    }

    private boolean isWebp(byte[] b) {
        return b.length >= 12
                && b[0] == 'R'
                && b[1] == 'I'
                && b[2] == 'F'
                && b[3] == 'F'
                && b[8] == 'W'
                && b[9] == 'E'
                && b[10] == 'B'
                && b[11] == 'P';
    }
}
