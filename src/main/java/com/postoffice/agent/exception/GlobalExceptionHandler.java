package com.postoffice.agent.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Pattern PG_KEY_PATTERN =
            Pattern.compile("Key \\(([^)]+)\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MYSQL_KEY_PATTERN =
            Pattern.compile("for key '([^']+)'", Pattern.CASE_INSENSITIVE);

    // ---------------------------------------------------------------------
    // Domain / business exceptions
    // ---------------------------------------------------------------------

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(ResourceNotFoundException exception, HttpServletRequest request) {
        return buildResponse(HttpStatus.NOT_FOUND, exception.getMessage(), request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, String>> handleNoResourceFound(NoResourceFoundException ex) {
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(Map.of(
                        "error", "Resource not found",
                        "message", "The requested resource does not exist."
                ));
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiErrorResponse> handleConflict(ConflictException exception, HttpServletRequest request) {
        return buildResponse(HttpStatus.CONFLICT, exception.getMessage(), request);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusinessException(BusinessException exception, HttpServletRequest request) {
        return buildResponse(HttpStatus.BAD_REQUEST, exception.getMessage(), request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(AccessDeniedException exception, HttpServletRequest request) {
        log.warn("Access denied. method={}, path={}, message={}", request.getMethod(), request.getRequestURI(), exception.getMessage());
        return buildResponse(HttpStatus.FORBIDDEN,
                exception.getMessage() != null ? exception.getMessage() : "You are not authorized to perform this operation.",
                request);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiErrorResponse> handleAuthenticationException(AuthenticationException exception, HttpServletRequest request) {
        return buildResponse(HttpStatus.UNAUTHORIZED, "Authentication failed. Please provide valid credentials.", request);
    }

    // ---------------------------------------------------------------------
    // Validation
    // ---------------------------------------------------------------------

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidationErrors(
            MethodArgumentNotValidException exception,
            HttpServletRequest request) {

        Map<String, String> fieldErrors = new LinkedHashMap<>();

        exception.getBindingResult()
                .getFieldErrors()
                .forEach(error ->
                        fieldErrors.merge(
                                error.getField(),
                                error.getDefaultMessage(),
                                (existing, incoming) -> existing + "; " + incoming
                        ));

        return buildResponse(
                HttpStatus.BAD_REQUEST,
                "Validation failed. Please correct the highlighted fields.",
                request,
                fieldErrors
        );
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiErrorResponse> handleBindException(
            BindException exception,
            HttpServletRequest request) {

        Map<String, String> fieldErrors = new LinkedHashMap<>();

        exception.getBindingResult()
                .getFieldErrors()
                .forEach(error ->
                        fieldErrors.merge(
                                error.getField(),
                                error.getDefaultMessage(),
                                (existing, incoming) -> existing + "; " + incoming
                        ));

        return buildResponse(
                HttpStatus.BAD_REQUEST,
                "Validation failed. Please correct the highlighted fields.",
                request,
                fieldErrors
        );
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleHandlerMethodValidation(
            HandlerMethodValidationException exception,
            HttpServletRequest request) {

        Map<String, String> fieldErrors = new LinkedHashMap<>();

        exception.getParameterValidationResults().forEach(result -> {
            String name = result.getMethodParameter().getParameterName();
            if (name == null) {
                name = "parameter";
            }
            final String key = name;
            result.getResolvableErrors().forEach(err ->
                    fieldErrors.merge(key, err.getDefaultMessage(), (a, b) -> a + "; " + b)
            );
        });

        return buildResponse(
                HttpStatus.BAD_REQUEST,
                "Validation failed. Please correct the highlighted fields.",
                request,
                fieldErrors
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(ConstraintViolationException exception, HttpServletRequest request) {

        Map<String, String> violations = new LinkedHashMap<>();
        exception.getConstraintViolations()
                .forEach(violation ->
                        violations.merge(
                                violation.getPropertyPath().toString(),
                                violation.getMessage(),
                                (a, b) -> a + "; " + b)
                );

        return buildResponse(HttpStatus.BAD_REQUEST, "Validation failed.", request, violations);
    }


    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidRequestBody(HttpMessageNotReadableException exception, HttpServletRequest request) {
        log.warn("Malformed request body. method={}, path={}", request.getMethod(), request.getRequestURI());
        return buildResponse(HttpStatus.BAD_REQUEST,
                "The request body is invalid. Check the JSON structure, field types, date format, and enum values.",
                request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(MissingServletRequestParameterException exception, HttpServletRequest request) {
        return buildResponse(HttpStatus.BAD_REQUEST,
                "Required request parameter '" + exception.getParameterName() + "' is missing.",
                request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception, HttpServletRequest request) {
        String requiredType = exception.getRequiredType() != null
                ? exception.getRequiredType().getSimpleName()
                : "unknown";
        String message = "Invalid value for parameter '" + exception.getName() + "'. Expected type: " + requiredType;
        return buildResponse(HttpStatus.BAD_REQUEST, message, request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception, HttpServletRequest request) {
        return buildResponse(HttpStatus.METHOD_NOT_ALLOWED,
                "HTTP method '" + exception.getMethod() + "' is not supported for this endpoint.",
                request);
    }

    // ---------------------------------------------------------------------
    // Database constraint handling
    //   - unique violation            -> 400 with field name in details
    //   - not-null / null-in-column   -> 400 with generic message
    //   - anything else (FK, check)   -> 409 conflict
    // ---------------------------------------------------------------------

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleDataIntegrityViolation(
            DataIntegrityViolationException exception,
            HttpServletRequest request) {

        Throwable root = exception.getMostSpecificCause();
        String rootMsg = root != null ? root.getMessage() : null;
        String lower = rootMsg == null ? "" : rootMsg.toLowerCase();

        boolean isUnique =
                exception instanceof DuplicateKeyException
                        || lower.contains("duplicate")
                        || lower.contains("unique constraint")
                        || lower.contains("unique index");

        boolean isNotNull =
                lower.contains("not-null")
                        || lower.contains("null value in column")
                        || lower.contains("cannot insert the value null");

        if (isUnique) {
            String field = extractFieldFromConstraint(rootMsg);
            String message = field != null
                    ? "A record with this " + field + " already exists."
                    : "A unique field is already in use.";

            log.warn("Unique constraint violation at {}: field={}, cause={}",
                    request.getRequestURI(), field, rootMsg);

            Map<String, String> details = field != null ? Map.of(field, message) : null;
            return buildResponse(HttpStatus.BAD_REQUEST, message, request, details);
        }

        if (isNotNull) {
            log.warn("NOT NULL violation at {}: {}", request.getRequestURI(), rootMsg);
            return buildResponse(HttpStatus.BAD_REQUEST,
                    "A required field was missing when saving the record.",
                    request);
        }

        log.warn("Database constraint violation at {}: {}", request.getRequestURI(), rootMsg);
        return buildResponse(HttpStatus.CONFLICT,
                "The request conflicts with existing data. A related record may prevent this operation.",
                request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException exception, HttpServletRequest request) {
        return buildResponse(HttpStatus.BAD_REQUEST, exception.getMessage(), request);
    }


    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpectedException(Exception exception, HttpServletRequest request) {
        log.error("Unexpected error at {}", request.getRequestURI(), exception);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred. Please try again later.",
                request);
    }



    private String extractFieldFromConstraint(String rootMsg) {
        if (rootMsg == null || rootMsg.isBlank()) {
            return null;
        }

        Matcher pg = PG_KEY_PATTERN.matcher(rootMsg);
        if (pg.find()) {
            return pg.group(1).split(",")[0].trim();
        }

        Matcher mysql = MYSQL_KEY_PATTERN.matcher(rootMsg);
        if (mysql.find()) {
            return mysql.group(1).trim();
        }

        return null;
    }

    private ResponseEntity<ApiErrorResponse> buildResponse(
            HttpStatus status,
            String message,
            HttpServletRequest request) {

        return buildResponse(status, message, request, null);
    }

    private ResponseEntity<ApiErrorResponse> buildResponse(
            HttpStatus status,
            String message,
            HttpServletRequest request,
            Object details) {

        ApiErrorResponse response = ApiErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(status.value())
                .error(status.getReasonPhrase())
                .message(message)
                .path(request.getRequestURI())
                .details(details)
                .build();

        return ResponseEntity.status(status).body(response);
    }
}