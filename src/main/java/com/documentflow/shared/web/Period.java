package com.documentflow.shared.web;

import com.documentflow.shared.error.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;

/**
 * Filtro por período em dias inteiros, com as duas pontas incluídas e opcionais. Os usuários são do
 * Brasil: o dia é o do horário de Brasília.
 */
public record Period(LocalDate from, LocalDate to) {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    public Period {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Período inválido: 'from' é depois de 'to'.");
        }
        if (outOfRange(from) || outOfRange(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Período inválido: use datas entre os anos 1900 e 2999.");
        }
    }

    /** Primeiro instante do período, ou {@code null} se ele não tem começo. */
    public Instant start() {
        return from == null ? null : from.atStartOfDay(ZONE).toInstant();
    }

    /** Primeiro instante depois do período, ou {@code null} se ele não tem fim. */
    public Instant end() {
        return to == null ? null : to.plusDays(1).atStartOfDay(ZONE).toInstant();
    }

    private static boolean outOfRange(LocalDate date) {
        return date != null && (date.getYear() < 1900 || date.getYear() > 2999);
    }
}
