package com.documentflow.registry;

import java.util.UUID;

/** Uma linha do de-para de um fornecedor. */
public record ItemCodeView(UUID id, String supplierCode, String internalCode) {
}
