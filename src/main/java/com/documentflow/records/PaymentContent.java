package com.documentflow.records;

import com.documentflow.shared.taxid.AccessKey;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Os dados de um pagamento, já normalizados.
 *
 * @param externalReference  identificador do pagamento no sistema de quem paga; é o que evita duplicar
 * @param invoiceAccessKey   chave da nota paga; nula se o arquivo não informa
 * @param invoiceNumber      número da nota paga; nulo se o arquivo não informa
 */
public record PaymentContent(String externalReference, LocalDate paymentDate, BigDecimal amount,
        AccessKey invoiceAccessKey, Integer invoiceNumber) {

    public PaymentContent {
        amount = amount.setScale(2);
    }
}
