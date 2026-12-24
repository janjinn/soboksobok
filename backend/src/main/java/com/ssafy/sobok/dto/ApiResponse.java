package com.ssafy.sobok.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

public record ApiResponse<T>(

    boolean success,

    @JsonInclude(JsonInclude.Include.NON_NULL)
    String code,

    String message,

    T data

) {

    public static <T> ApiResponse<T> ok(
            String message, T data) {

        return new ApiResponse<>(
            true, null, message, data
        );
    }

    public static ApiResponse<Void> fail(
            String code, String message) {

        return new ApiResponse<>(
            false, code, message, null
        );
    }
}