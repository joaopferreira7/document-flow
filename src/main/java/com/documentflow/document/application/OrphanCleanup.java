package com.documentflow.document.application;

import com.documentflow.document.persistence.DocumentRepository;
import com.documentflow.document.storage.FileStorage;
import com.documentflow.shared.tenant.TenantContext;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Apaga o que um envio interrompido deixou no disco: arquivo sem documento e temporários. A carência
 * protege um envio em andamento, cujo arquivo já foi movido e cuja transação ainda não terminou.
 */
@Component
public class OrphanCleanup {

    private static final Logger log = LoggerFactory.getLogger(OrphanCleanup.class);

    private final FileStorage storage;
    private final DocumentRepository documents;
    private final Clock clock;
    private final Duration grace;

    OrphanCleanup(FileStorage storage, DocumentRepository documents, Clock clock,
            @Value("${documentflow.storage.orphan-grace:1h}") Duration grace) {
        this.storage = storage;
        this.documents = documents;
        this.clock = clock;
        this.grace = grace;
    }

    /** @return quantos arquivos foram apagados */
    public int run() {
        Instant limit = clock.instant().minus(grace);
        try {
            int removed = storage.purgeStaging(limit);
            for (String key : storage.keysModifiedBefore(limit)) {
                // entre organizações: aqui só importa se algum documento aponta para o arquivo
                if (!TenantContext.callAsSystem(() -> documents.existsByStorageKey(key))) {
                    storage.delete(key);
                    removed++;
                }
            }
            if (removed > 0) {
                log.info("Limpeza de armazenamento: {} arquivo(s) órfão(s) apagado(s)", removed);
            }
            return removed;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
