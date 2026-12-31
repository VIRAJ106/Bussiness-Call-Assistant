package com.dayclose.inventory.api;

import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;
import java.util.Map;

@RestControllerAdvice
@Order(0)
public class InventoryErrors {
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> handle(DataAccessException failure) {
        if (failure.getMostSpecificCause() instanceof SQLException error && error.getSQLState() != null
                && error.getSQLState().startsWith("IS")) {
            return ResponseEntity.status(409).body(Map.of("code", error.getSQLState(),
                    "detail", "Stock or reservation unavailable"));
        }
        throw failure;
    }
}
