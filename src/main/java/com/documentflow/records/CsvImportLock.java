package com.documentflow.records;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Uma importação de CSV por vez em cada organização, até o fim da transação. Sem isso, dois arquivos
 * com o mesmo pedido leriam o estado antigo e o mais velho poderia gravar por último.
 */
@Component
class CsvImportLock {

    private final JdbcClient jdbc;

    CsvImportLock(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void acquire(UUID organizationId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", "csv:" + organizationId)
                .query((rs, row) -> true).single();
    }
}
