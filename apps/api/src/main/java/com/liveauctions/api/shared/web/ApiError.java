package com.liveauctions.api.shared.web;

import java.util.Map;

/** The single error shape of the OpenAPI contract: { code, message, params }. */
public record ApiError(String code, String message, Map<String, Object> params) {

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, Map.of());
    }

    public static ApiError invalidField(String field, String message) {
        return new ApiError("VALIDATION_ERROR", message, Map.of("field", field));
    }
}