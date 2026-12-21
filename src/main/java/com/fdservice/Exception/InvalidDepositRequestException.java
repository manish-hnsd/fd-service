package com.fdservice.Exception;

import com.fdservice.dto.FieldErrorDetail;

import java.util.List;

public class InvalidDepositRequestException extends RuntimeException {
    private final List<FieldErrorDetail> errors;

    public InvalidDepositRequestException(String field, String message) {
        super(message);
        this.errors = List.of(new FieldErrorDetail(field, message));
    }

    public List<FieldErrorDetail> getErrors() {
        return errors;
    }
}