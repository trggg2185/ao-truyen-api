package com.example.mymangaapp.mymangaapp.exception;

import com.example.mymangaapp.mymangaapp.dto.common.ApiResponse;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import jakarta.validation.ConstraintViolation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<?>> unexpected(Exception exception) {
        log.error("Unexpected request error", exception);
        return respond(exception instanceof RuntimeException
                ? ResponseCode.RUNTIME_EXCEPTION : ResponseCode.UNCATEGORIZED_ERROR);
    }

    @ExceptionHandler(AppException.class)
    ResponseEntity<ApiResponse<?>> applicationError(AppException exception) {
        return respond(exception.getResponseCode());
    }

    @ExceptionHandler(AuthorizationDeniedException.class)
    ResponseEntity<ApiResponse<?>> accessDenied() {
        return respond(ResponseCode.UNAUTHORIZED);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiResponse<?>> fileTooLarge() {
        return respond(ResponseCode.FILE_SIZE_INVALID);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiResponse<?>> dataIntegrityError() {
        return respond(ResponseCode.DATA_INTEGRITY_VIOLATION);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiResponse<?>> malformedBody(HttpMessageNotReadableException exception) {
        return respond(exception.getCause() instanceof InvalidFormatException
                ? ResponseCode.FIELD_VALUE_INVALID : ResponseCode.HTTP_MESSAGE_NOT_READABLE);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingRequestValueException.class,
            HandlerMethodValidationException.class})
    ResponseEntity<ApiResponse<?>> invalidParameter() {
        return respond(ResponseCode.FIELD_VALUE_INVALID);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ApiResponse<?>> missingMultipartFile() {
        return respond(ResponseCode.FILE_REQUIRED);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse<?>> unsupportedMethod() {
        return respond(ResponseCode.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiResponse<?>> missingResource() {
        return respond(ResponseCode.ENDPOINT_NOT_FOUND);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiResponse<?>> validationFailed(MethodArgumentNotValidException exception) {
        FieldError field = exception.getFieldError();
        if (field == null || field.isBindingFailure() || field.getDefaultMessage() == null) {
            return respond(ResponseCode.FIELD_VALUE_INVALID);
        }

        ResponseCode code;
        try {
            code = ResponseCode.valueOf(field.getDefaultMessage());
        } catch (IllegalArgumentException ignored) {
            return respond(ResponseCode.FIELD_VALUE_INVALID);
        }

        String message = code.getMessage();
        if (field.contains(ConstraintViolation.class)) {
            var attributes = field.unwrap(ConstraintViolation.class).getConstraintDescriptor().getAttributes();
            for (String name : new String[]{"min", "max"}) {
                if (attributes.containsKey(name)) {
                    message = message.replace("{" + name + "}", attributes.get(name).toString());
                }
            }
        }
        return respond(code, message);
    }

    private ResponseEntity<ApiResponse<?>> respond(ResponseCode code) {
        return respond(code, code.getMessage());
    }

    private ResponseEntity<ApiResponse<?>> respond(ResponseCode code, String message) {
        return ResponseEntity.status(code.getHttpStatusCode()).body(ApiResponse.builder()
                .code(code.getCode()).message(message).build());
    }
}
