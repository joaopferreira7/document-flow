package com.documentflow.ingestion;

import com.documentflow.document.DocumentProcessing;
import com.documentflow.processing.Job;
import com.documentflow.processing.JobHandler;
import com.documentflow.processing.JobType;
import com.documentflow.processing.PermanentJobFailure;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * Passo provisório da importação: relê o arquivo e confere tamanho e SHA-256. Um documento
 * {@code PROCESSED} nesta fase quer dizer "arquivo íntegro", ainda não "dados extraídos".
 */
@Component
class IngestionHandler implements JobHandler {

    private final DocumentProcessing documents;

    IngestionHandler(DocumentProcessing documents) {
        this.documents = documents;
    }

    @Override
    public JobType type() {
        return JobType.INGESTION;
    }

    @Override
    public void started(Job job) {
        documents.started(job.documentId());
    }

    @Override
    public Runnable run(Job job) throws IOException, NoSuchAlgorithmException {
        DocumentProcessing.StoredFile file = documents.describe(job.documentId());
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long size = 0;
        try (InputStream content = documents.open(file)) {
            byte[] buffer = new byte[16 * 1024];
            for (int read = content.read(buffer); read != -1; read = content.read(buffer)) {
                digest.update(buffer, 0, read);
                size += read;
            }
        }
        if (size != file.sizeBytes() || !HexFormat.of().formatHex(digest.digest()).equals(file.sha256())) {
            throw new PermanentJobFailure("FILE_CHANGED", "O arquivo guardado não confere com o enviado.");
        }
        return () -> documents.processed(job.documentId());
    }

    @Override
    public void retrying(Job job, String reason) {
        documents.requeued(job.documentId(), reason);
    }

    @Override
    public void rejected(Job job, String reason) {
        documents.rejected(job.documentId(), reason);
    }

    @Override
    public void exhausted(Job job, String reason) {
        documents.failed(job.documentId(), reason);
    }
}
