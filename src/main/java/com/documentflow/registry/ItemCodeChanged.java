package com.documentflow.registry;

import java.util.UUID;

/** O de-para de um código de fornecedor mudou. Publicado na mesma transação da mudança. */
public record ItemCodeChanged(UUID supplierId, String supplierCode) {
}
