package com.documentflow.support;

import java.nio.charset.StandardCharsets;

/**
 * Arquivos CSV de pedidos e pagamentos inventados para os testes. Os cabeçalhos são escritos aqui, sem
 * o código da aplicação: se uma coluna mudar de nome, o teste precisa reclamar.
 */
public final class CsvFiles {

    public static final String ORDER_HEADER = "company_cnpj;order_number;supplier_cnpj;supplier_name;issue_date;"
            + "expected_delivery_date;line_number;item_code;gtin;description;unit;quantity;unit_price";
    public static final String PAYMENT_HEADER = "company_cnpj;external_reference;supplier_cnpj;payment_date;amount;"
            + "invoice_access_key;invoice_number";

    private static final String COMPANY = "11222333000181";

    private CsvFiles() {
    }

    public static byte[] orders(String... lines) {
        return csv(ORDER_HEADER, lines);
    }

    public static byte[] payments(String... lines) {
        return csv(PAYMENT_HEADER, lines);
    }

    /** Uma linha de pedido da empresa e do fornecedor dos testes, sem GTIN. */
    public static String orderLine(String orderNumber, int line, String itemCode, String quantity, String unitPrice) {
        return String.join(";", COMPANY, orderNumber, NfeXml.SUPPLIER, "Fornecedor do CSV", "01/09/2026", "",
                Integer.toString(line), itemCode, "", "Produto " + itemCode, "UN", quantity, unitPrice);
    }

    public static String paymentLine(String reference, String amount, String accessKey, Integer invoiceNumber) {
        return String.join(";", COMPANY, reference, NfeXml.SUPPLIER, "15/10/2026", amount,
                accessKey == null ? "" : accessKey, invoiceNumber == null ? "" : invoiceNumber.toString());
    }

    private static byte[] csv(String header, String... lines) {
        return (header + "\n" + String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8);
    }
}
