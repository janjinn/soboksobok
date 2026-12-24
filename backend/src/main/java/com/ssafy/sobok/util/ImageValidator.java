package com.ssafy.sobok.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import com.ssafy.sobok.exception.ApiException;

@Component
public class ImageValidator {

    // 최대 파일 크기: 10MB
    public static final long MAX_FILE_SIZE =
            10L * 1024 * 1024;

    // 최대 이미지 픽셀 수: 2,500만
    private static final long MAX_PIXELS = 25_000_000L;

    // 허용 확장자
    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of("jpg", "jpeg", "png");

    // 허용 MIME Type
    private static final Set<String> ALLOWED_CONTENT_TYPES =
            Set.of("image/jpeg", "image/png");

    // 검증 결과를 담는 내부 객체
    public record ValidatedImage(
            String fileName,
            String contentType,
            long size,
            int width,
            int height
    ) {}

    // 전체 이미지 검증
    public ValidatedImage validate(MultipartFile file) {

        // 1. 빈 파일 검사
        validateEmpty(file);

        // 2. 파일 용량 검사
        validateSize(file);

        // 3. 파일명 및 확장자 검사
        String fileName = getFileName(file);
        String extension = validateExtension(fileName);

        // 4. MIME Type 검사
        String contentType = validateContentType(file);

        // 5. 실제 이미지 데이터 검사
        return validateImageContent(
                file,
                fileName,
                extension,
                contentType
        );
    }

    // 1. 빈 파일 검사
    private void validateEmpty(MultipartFile file) {

        if (file == null || file.isEmpty()) {

            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "EMPTY_IMAGE",
                    "업로드할 이미지 파일을 선택해주세요."
            );
        }
    }

    // 2. 파일 용량 검사
    private void validateSize(MultipartFile file) {

        if (file.getSize() > MAX_FILE_SIZE) {

            throw new ApiException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "IMAGE_TOO_LARGE",
                    "이미지 파일은 10MB 이하만 업로드할 수 있습니다."
            );
        }
    }

    // 파일명 가져오기
    private String getFileName(MultipartFile file) {

        String originalName = file.getOriginalFilename();

        if (originalName == null || originalName.isBlank()) {
            throw invalidType();
        }

        // 파일명에 경로가 포함되어 있으면 파일명만 추출
        String normalized = originalName.replace('\\', '/');

        String fileName = normalized.substring(
                normalized.lastIndexOf('/') + 1
        );

        if (fileName.isBlank()
                || fileName.length() > 255
                || fileName.chars().anyMatch(
                    Character::isISOControl
                )) {

            throw invalidType();
        }

        return fileName;
    }

    // 3. 파일 확장자 검사
    private String validateExtension(String fileName) {

        int dotIndex = fileName.lastIndexOf('.');

        if (dotIndex <= 0
                || dotIndex == fileName.length() - 1) {

            throw invalidType();
        }

        String extension = fileName
                .substring(dotIndex + 1)
                .toLowerCase(Locale.ROOT);

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw invalidType();
        }

        return extension;
    }

    // 4. MIME Type 검사
    private String validateContentType(MultipartFile file) {

        String contentType = file.getContentType();

        if (contentType == null) {
            throw invalidType();
        }

        contentType = contentType.toLowerCase(Locale.ROOT);

        if (!ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw invalidType();
        }

        return contentType;
    }

    // 5. 실제 이미지 데이터 검사
    private ValidatedImage validateImageContent(
            MultipartFile file,
            String fileName,
            String extension,
            String contentType) {

        try (
            InputStream input = file.getInputStream();

            ImageInputStream imageInput =
                new MemoryCacheImageInputStream(input)
        ) {

            // 실제 이미지 데이터를 인식할 수 있는 Reader 조회
            Iterator<ImageReader> readers =
                    ImageIO.getImageReaders(imageInput);

            if (!readers.hasNext()) {
                throw invalidImage();
            }

            ImageReader reader = readers.next();

            try {

                reader.setInput(
                        imageInput,
                        true,
                        true
                );

                // 실제 이미지 포맷 확인
                String format = reader.getFormatName()
                        .toLowerCase(Locale.ROOT);

                String actualContentType = switch (format) {

                    case "jpeg", "jpg" -> "image/jpeg";

                    case "png" -> "image/png";

                    default -> throw invalidType();
                };

                // 확장자에 해당하는 MIME Type
                String expectedContentType =
                        extension.equals("png")
                            ? "image/png"
                            : "image/jpeg";

                // 실제 형식과 확장자, MIME Type이 일치하는지 확인
                if (!actualContentType.equals(contentType)
                        || !actualContentType.equals(
                            expectedContentType
                        )) {

                    throw invalidType();
                }

                // 이미지 가로, 세로 크기 확인
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);

                // 해상도 검사
                validateResolution(width, height);

                // 실제 이미지 디코딩 가능 여부 검사
                if (reader.read(0) == null) {
                    throw invalidImage();
                }

                // 최종 검증 결과 반환
                return new ValidatedImage(
                        fileName,
                        actualContentType,
                        file.getSize(),
                        width,
                        height
                );

            } finally {

                // Reader 자원 해제
                reader.dispose();
            }

        } catch (IOException e) {

            throw invalidImage();
        }
    }

    // 이미지 해상도 검사
    private void validateResolution(
            int width, int height) {

        if (width <= 0 || height <= 0
                || (long) width * height > MAX_PIXELS) {

            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "IMAGE_RESOLUTION_TOO_LARGE",
                    "이미지 해상도가 너무 크거나 올바르지 않습니다."
            );
        }
    }

    // 지원하지 않는 파일 형식
    private ApiException invalidType() {

        return new ApiException(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "INVALID_IMAGE_TYPE",
                "JPG, JPEG, PNG 이미지 파일만 업로드할 수 있습니다."
        );
    }

    // 정상적으로 읽을 수 없는 이미지
    private ApiException invalidImage() {

        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_IMAGE_CONTENT",
                "정상적인 이미지 파일이 아닙니다. 다시 업로드해주세요."
        );
    }
}