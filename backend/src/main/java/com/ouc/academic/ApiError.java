package com.ouc.academic;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;

public class ApiError extends RuntimeException {
    final int status;
    final String code;

    ApiError(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
    static ApiError bad(String message) { return new ApiError(400, "VALIDATION_FAILED", message); }
    static ApiError auth() { return new ApiError(401, "AUTH_REQUIRED", "请重新登录。"); }
    static ApiError denied() { return new ApiError(403, "ACCESS_DENIED", "当前身份无权访问这项内容。"); }
    static ApiError missing() { return new ApiError(404, "NOT_FOUND", "记录不存在，可能已被删除。"); }
    static ApiError conflict(String code, String message) { return new ApiError(409, code, message); }
    static ApiError rate() { return new ApiError(429, "RATE_LIMITED", "请求过于频繁，请稍后重试。"); }

    Map<String, String> body() {
        return Map.of("code", code, "message", getMessage(), "requestId", UUID.randomUUID().toString());
    }

    void write(HttpServletResponse response, com.fasterxml.jackson.databind.ObjectMapper mapper) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        if (status == 429) response.setHeader("Retry-After", "60");
        mapper.writeValue(response.getOutputStream(), body());
    }
}

@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(ApiError.class)
    ResponseEntity<?> business(ApiError error) {
        var response = ResponseEntity.status(error.status);
        if (error.status == 429) response.header("Retry-After", "60");
        return response.body(error.body());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class})
    ResponseEntity<?> malformed(Exception error) {
        return business(ApiError.bad("请检查请求格式和参数。"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> integrity(DataIntegrityViolationException error) {
        if (error instanceof DuplicateKeyException) {
            return business(ApiError.conflict("DUPLICATE_VALUE", "该编号、账号、班级或选课记录已存在。"));
        }
        return business(ApiError.conflict("RESOURCE_REFERENCED", "关联记录不存在或仍在使用，请先检查关联数据。"));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<?> database(DataAccessException error) {
        if (error instanceof org.springframework.dao.PessimisticLockingFailureException) {
            return business(ApiError.conflict("CONCURRENT_UPDATE", "另一项操作正在修改记录，请稍后重试。"));
        }
        return business(new ApiError(503, "DATABASE_UNAVAILABLE", "数据库暂时不可用，请稍后重试。"));
    }
}

record Input(JsonNode data) {
    Input {
        if (data == null || !data.isObject()) throw ApiError.bad("请提交有效的表单。");
    }
    String text(String field, String label, int max) {
        JsonNode value = data.path(field);
        String result = value.isTextual() ? value.textValue().strip() : "";
        if (result.isBlank() || result.codePointCount(0, result.length()) > max) {
            throw ApiError.bad(label + "不能为空，且最多 " + max + " 字。");
        }
        return result;
    }
    String password(String field) {
        JsonNode value = data.path(field);
        if (!value.isTextual() || value.textValue().length() > 256) throw ApiError.bad("请输入有效的密码。");
        return value.textValue();
    }
    String optional(String field, String label, int max) {
        var value = data.path(field);
        if (value.isMissingNode() || value.isNull()) return null;
        if (value.isTextual() && value.textValue().isBlank()) return null;
        return text(field, label, max);
    }
    boolean bool(String field, String label) {
        var value = data.path(field);
        if (!value.isBoolean()) throw ApiError.bad("请选择有效的" + label + "。");
        return value.booleanValue();
    }
    long id(String field) { return idValue(data.path(field), field); }
    static long idValue(JsonNode node, String field) {
        return parseId(node.isTextual() ? node.textValue() : "", field);
    }
    static long parseId(String value, String field) {
        try {
            if (value.matches("[1-9][0-9]{0,18}")) return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            // Consistent field error for values outside the supported range.
        }
        throw ApiError.bad(field + " 必须是有效编号。");
    }
    long numberId(String field, String label) {
        long id = id(field);
        if (id < 100_000_000 || id > 999_999_999) throw ApiError.bad(label + "必须是 9 位数字。");
        return id;
    }
    int integer(String field, String label, int min, int max) {
        JsonNode value = data.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < min || value.intValue() > max) {
            throw ApiError.bad(label + "必须是 " + min + " 至 " + max + " 的整数。");
        }
        return value.intValue();
    }
    BigDecimal decimal(String field, String label, int decimals, String min, String max, boolean nullable) {
        JsonNode value = data.path(field);
        if (nullable && value.isNull()) return null;
        if (!value.isNumber()) throw ApiError.bad("请输入有效的" + label + "。");
        BigDecimal number = value.decimalValue();
        if (number.stripTrailingZeros().scale() > decimals || number.compareTo(new BigDecimal(min)) < 0
                || number.compareTo(new BigDecimal(max)) > 0) {
            throw ApiError.bad(label + "范围为 " + min + " 至 " + max + "，最多 " + decimals + " 位小数。");
        }
        return number;
    }
    static LocalDate date(String value) {
        try {
            if (value.isEmpty()) return null;
            LocalDate date = LocalDate.parse(value);
            if (date.getYear() < 1900 || date.getYear() > 9998) throw ApiError.bad("日期超出可查询范围。");
            return date;
        } catch (DateTimeParseException error) {
            throw ApiError.bad("请输入有效日期。");
        }
    }
}
