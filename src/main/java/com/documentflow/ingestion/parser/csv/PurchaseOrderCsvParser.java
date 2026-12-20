package com.documentflow.ingestion.parser.csv;

import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.Normalizer;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.records.PurchaseOrderContent;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.TaxId;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Pedidos de compra: uma linha por item, e as linhas com a mesma empresa e o mesmo número formam um
 * pedido. Uma linha errada rejeita o arquivo inteiro, com todos os erros (RF-023).
 */
@Component
public class PurchaseOrderCsvParser implements DocumentParser {

    /** Os totais são {@code numeric(15,2)}: 13 dígitos antes da vírgula. */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999.99");

    private record Key(Cnpj company, String orderNumber) {
    }

    /** O que se repete em todas as linhas de um pedido. */
    private record Header(TaxId supplier, String supplierName, LocalDate issueDate, LocalDate expectedDeliveryDate) {
    }

    private static final class Order {
        private final Header header;
        private final int firstLine;
        private final List<PurchaseOrderContent.Item> items = new ArrayList<>();
        private final List<Integer> lines = new ArrayList<>();
        private final Set<Integer> lineNumbers = new HashSet<>();

        private Order(Header header, int firstLine) {
            this.header = header;
            this.firstLine = firstLine;
        }
    }

    @Override
    public DocumentType type() {
        return CsvTemplate.PURCHASE_ORDERS.type();
    }

    @Override
    public String version() {
        return "csv-1";
    }

    @Override
    public ParseResult parse(InputStream content) {
        Issues issues = new Issues();
        Map<Key, Order> orders = new LinkedHashMap<>();
        for (CsvRow row : CsvFile.read(content, CsvTemplate.PURCHASE_ORDERS, issues)) {
            read(row, orders);
        }

        List<ParseResult.CsvOrder> result = new ArrayList<>();
        orders.forEach((key, order) -> {
            PurchaseOrderContent purchaseOrder = new PurchaseOrderContent(key.orderNumber(), order.header.issueDate(),
                    order.header.expectedDeliveryDate(), order.items);
            if (purchaseOrder.totalAmount().compareTo(MAX_AMOUNT) > 0) {
                issues.add("INVALID_VALUE", "quantity", order.firstLine,
                        "O total do pedido passa do limite aceito.");
            }
            result.add(new ParseResult.CsvOrder(key.company(), order.header.supplier(), order.header.supplierName(),
                    purchaseOrder, order.lines));
        });
        return issues.isEmpty() ? new ParseResult.PurchaseOrders(result) : issues.rejected();
    }

    private void read(CsvRow row, Map<Key, Order> orders) {
        Cnpj company = row.required("company_cnpj", Cnpj::parse, CsvValues.CNPJ_EXPECTED);
        String orderNumber = row.required("order_number", CsvValues.orderNumber(60), "até 60 caracteres");
        TaxId supplier = row.required("supplier_cnpj", CsvValues::taxId, CsvValues.TAX_ID_EXPECTED);
        String supplierName = row.required("supplier_name", CsvValues.text(150), "até 150 caracteres");
        LocalDate issueDate = row.required("issue_date", CsvValues::date, CsvValues.DATE_EXPECTED);
        LocalDate expected = row.optional("expected_delivery_date", CsvValues::date, CsvValues.DATE_EXPECTED);
        Integer lineNumber = row.required("line_number", CsvValues.integer(999_999), "um número de 1 a 999999");
        String itemCode = row.required("item_code", CsvValues.text(60), "até 60 caracteres");
        String gtin = Normalizer.gtin(row.values().get("gtin"));
        String description = row.required("description", CsvValues.text(200), "até 200 caracteres");
        String unit = row.required("unit", CsvValues::unit, "até 6 caracteres");
        BigDecimal quantity = row.required("quantity", CsvValues.positiveDecimal(11, 4),
                "maior que zero, com vírgula decimal, sem separador de milhar e até 4 casas");
        BigDecimal unitPrice = row.required("unit_price", CsvValues.decimal(11, 10),
                "com vírgula decimal, sem separador de milhar e até 10 casas");

        if (company == null || orderNumber == null) {
            return;
        }
        Header header = new Header(supplier, supplierName, issueDate, expected);
        boolean headerRead = supplier != null && supplierName != null && issueDate != null
                && (expected != null || !row.values().containsKey("expected_delivery_date"));
        boolean itemRead = lineNumber != null && itemCode != null && description != null && unit != null
                && quantity != null && unitPrice != null;
        if (!headerRead) {
            return;
        }
        Order order = orders.computeIfAbsent(new Key(company, orderNumber), key -> new Order(header, row.line()));
        if (!agrees(row, order, header) || !itemRead) {
            return;
        }
        if (!order.lineNumbers.add(lineNumber)) {
            row.issues().add("DUPLICATE_LINE", "line_number", row.line(),
                    "O número de linha se repete no mesmo pedido.");
            return;
        }
        PurchaseOrderContent.Item item = new PurchaseOrderContent.Item(lineNumber, itemCode, gtin, description, unit,
                quantity, unitPrice);
        if (item.totalAmount().compareTo(MAX_AMOUNT) > 0) {
            row.issues().add("INVALID_VALUE", "quantity", row.line(), "Quantidade vezes preço passa do limite aceito.");
            return;
        }
        order.items.add(item);
        order.lines.add(row.line());
    }

    private boolean agrees(CsvRow row, Order order, Header header) {
        Header first = order.header;
        boolean agrees = same(row, order, "supplier_cnpj", first.supplier(), header.supplier());
        agrees &= same(row, order, "supplier_name", first.supplierName(), header.supplierName());
        agrees &= same(row, order, "issue_date", first.issueDate(), header.issueDate());
        agrees &= same(row, order, "expected_delivery_date", first.expectedDeliveryDate(),
                header.expectedDeliveryDate());
        return agrees;
    }

    private boolean same(CsvRow row, Order order, String column, Object first, Object current) {
        if (Objects.equals(first, current)) {
            return true;
        }
        row.issues().add("INCONSISTENT_ORDER", column, row.line(),
                "A coluna '" + column + "' difere da primeira linha deste pedido, a linha " + order.firstLine + ".");
        return false;
    }
}
