package com.ssafy.sobok.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.ssafy.sobok.dto.ApiResponse;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.HttpMediaTypeNotSupportedException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    // 비즈니스 예외 처리
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> handleApiException(
            ApiException e) {

        return ResponseEntity
                .status(e.getStatus())
                .body(ApiResponse.fail(
                    e.getCode(),
                    e.getMessage()
                ));
    }

    // 입력값 검증 실패
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(
            MethodArgumentNotValidException e) {

        String message = e.getBindingResult()
                .getFieldErrors()
                .stream()
                .findFirst()
                .map(error ->
                    error.getField() + ": "
                    + error.getDefaultMessage()
                )
                .orElse("입력값을 확인해주세요.");

        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(
                    "INVALID_INPUT",
                    message
                ));
    }

    // 잘못된 JSON 형식
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleInvalidJson(
            HttpMessageNotReadableException e) {

        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(
                    "INVALID_JSON",
                    "요청 데이터 형식을 확인해주세요."
                ));
    }

    // 로그인 실패
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiResponse<Void>> handleLoginFailure(
            BadCredentialsException e) {

        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.fail(
                    "INVALID_CREDENTIALS",
                    "아이디 또는 비밀번호가 올바르지 않습니다."
                ));
    }
    
 // 최대 파일 업로드 용량 초과
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUploadSize(
            MaxUploadSizeExceededException e) {

        return ResponseEntity
                .status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(ApiResponse.fail(
                        "IMAGE_TOO_LARGE",
                        "이미지 파일은 10MB 이하만 업로드할 수 있습니다."
                ));
    }


    // 필수 multipart 데이터 누락
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingPart(
            MissingServletRequestPartException e) {

        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(
                        "MISSING_MULTIPART_PART",
                        e.getRequestPartName()
                                + " 항목을 입력해주세요."
                ));
    }


    // 잘못된 multipart 요청
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMultipart(
            MultipartException e) {

        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(
                        "INVALID_MULTIPART_REQUEST",
                        "이미지 업로드 요청 형식이 올바르지 않습니다."
                ));
    }


    // 지원하지 않는 HTTP Content-Type
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaType(
            HttpMediaTypeNotSupportedException e) {

        return ResponseEntity
                .status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResponse.fail(
                        "UNSUPPORTED_MEDIA_TYPE",
                        "지원하지 않는 요청 데이터 형식입니다."
                ));
    }
}