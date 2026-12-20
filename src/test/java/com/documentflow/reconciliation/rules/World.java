package com.documentflow.reconciliation.rules;

import com.documentflow.records.RecordsSnapshot;
import com.documentflow.records.RecordsSnapshot.Installment;
import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.InvoiceItem;
import com.documentflow.records.RecordsSnapshot.Order;
import com.documentflow.records.RecordsSnapshot.OrderItem;
import com.documentflow.records.RecordsSnapshot.Payment;
import com.documentflow.records.RecordsSnapshot.Resubmission;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Um conjunto de registros e vínculos montado à mão para as regras examinarem. */
final class World {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    final UUID company = UUID.randomUUID();
    final UUID otherCompany = UUID.randomUUID();
    final UUID supplier = UUID.randomUUID();
    /** Outra filial do mesmo fornecedor: mesma raiz de CNPJ. */
    final UUID supplierBranch = UUID.randomUUID();
    final UUID otherSupplier = UUID.randomUUID();

    private final List<Invoice> invoices = new ArrayList<>();
    private final List<Order> orders = new ArrayList<>();
    private final List<Payment> payments = new ArrayList<>();
    private final List<ReconciliationContext.OrderLink> orderLinks = new ArrayList<>();
    private final List<ReconciliationContext.ItemLink> itemLinks = new ArrayList<>();
    private final List<ReconciliationContext.PaymentLink> paymentLinks = new ArrayList<>();

    private final List<ReconciliationContext.Danfe> danfes = new ArrayList<>();

    /** Um DANFE recebido tantos dias antes de hoje; devolve o id do documento. */
    UUID danfe(String accessKey, int daysAgo) {
        UUID documentId = UUID.randomUUID();
        danfes.add(new ReconciliationContext.Danfe(documentId, accessKey, TODAY.minusDays(daysAgo)));
        return documentId;
    }

    static BigDecimal dec(String value) {
        return new BigDecimal(value);
    }

    /** Uma nota a ser montada. O total é a soma dos itens menos os descontos, se não for informado. */
    final class InvoiceSpec {

        private final UUID id = UUID.randomUUID();
        private final UUID source = UUID.randomUUID();
        private UUID ofCompany = company;
        private UUID ofSupplier = supplier;
        private int series = 1;
        private int number = 1000 + invoices.size();
        private BigDecimal total;
        private boolean active = true;
        private String orderReference;
        private Instant issuedAt = Instant.parse("2026-10-01T12:00:00Z").plusSeconds(invoices.size());
        private final List<InvoiceItem> items = new ArrayList<>();
        private final List<Installment> installments = new ArrayList<>();
        private final List<Resubmission> resubmissions = new ArrayList<>();

        InvoiceSpec company(UUID value) {
            ofCompany = value;
            return this;
        }

        InvoiceSpec supplier(UUID value) {
            ofSupplier = value;
            return this;
        }

        InvoiceSpec number(int value) {
            number = value;
            return this;
        }

        InvoiceSpec series(int value) {
            series = value;
            return this;
        }

        InvoiceSpec total(String value) {
            total = dec(value);
            return this;
        }

        InvoiceSpec cancelled() {
            active = false;
            return this;
        }

        InvoiceSpec cites(String orderNumber) {
            orderReference = orderNumber;
            return this;
        }

        InvoiceSpec item(String unit, String quantity, String unitPrice) {
            return item(unit, quantity, unitPrice, "0", true, null);
        }

        InvoiceSpec item(String unit, String quantity, String unitPrice, String discount, boolean inTotal,
                String orderNumber) {
            BigDecimal amount = dec(quantity).multiply(dec(unitPrice)).setScale(2, RoundingMode.HALF_UP);
            items.add(new InvoiceItem(UUID.randomUUID(), items.size() + 1, unit, dec(quantity), dec(unitPrice),
                    amount, dec(discount), inTotal, orderNumber));
            return this;
        }

        InvoiceSpec installment(String dueDate, String amount) {
            installments.add(new Installment(installments.size() + 1,
                    dueDate == null ? null : LocalDate.parse(dueDate), dec(amount)));
            return this;
        }

        InvoiceSpec resubmitted(boolean differs, String totalAmount) {
            resubmissions.add(new Resubmission(UUID.randomUUID(), differs, dec(totalAmount)));
            return this;
        }

        Invoice add() {
            BigDecimal sum = items.stream()
                    .filter(InvoiceItem::inProductsTotal)
                    .map(i -> i.totalAmount().subtract(i.discountAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            Invoice invoice = new Invoice(id, ofCompany, ofSupplier, source, "K" + id, series, number, issuedAt,
                    total != null ? total : sum, active, orderReference, List.copyOf(items),
                    List.copyOf(installments), List.copyOf(resubmissions));
            invoices.add(invoice);
            return invoice;
        }
    }

    final class OrderSpec {

        private final UUID id = UUID.randomUUID();
        private final String number;
        private UUID ofCompany = company;
        private UUID ofSupplier = supplier;
        private LocalDate expected;
        private final List<OrderItem> items = new ArrayList<>();

        private OrderSpec(String number) {
            this.number = number;
        }

        OrderSpec company(UUID value) {
            ofCompany = value;
            return this;
        }

        OrderSpec supplier(UUID value) {
            ofSupplier = value;
            return this;
        }

        OrderSpec expected(String date) {
            expected = LocalDate.parse(date);
            return this;
        }

        OrderSpec item(String unit, String quantity, String unitPrice) {
            items.add(new OrderItem(UUID.randomUUID(), items.size() + 1, unit, dec(quantity), dec(unitPrice)));
            return this;
        }

        Order add() {
            BigDecimal total = items.stream()
                    .map(i -> i.quantity().multiply(i.unitPrice()).setScale(2, RoundingMode.HALF_UP))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            Order order = new Order(id, ofCompany, ofSupplier, number, expected, total, List.copyOf(items));
            orders.add(order);
            return order;
        }
    }

    InvoiceSpec invoice() {
        return new InvoiceSpec();
    }

    OrderSpec order(String number) {
        return new OrderSpec(number);
    }

    Payment payment(String reference, String amount, String date) {
        return payment(company, supplier, reference, amount, date, null);
    }

    Payment payment(UUID ofCompany, UUID ofSupplier, String reference, String amount, String date,
            Integer invoiceNumber) {
        Payment payment = new Payment(UUID.randomUUID(), ofCompany, ofSupplier, reference, LocalDate.parse(date),
                dec(amount), null, invoiceNumber);
        payments.add(payment);
        return payment;
    }

    void link(Invoice invoice, Order order) {
        orderLinks.add(new ReconciliationContext.OrderLink(invoice.id(), order.id(), false));
    }

    void linkByHand(Invoice invoice, Order order) {
        orderLinks.add(new ReconciliationContext.OrderLink(invoice.id(), order.id(), true));
    }

    /** Liga o item de nota ao item de pedido; os índices começam em zero. */
    void link(Invoice invoice, int item, Order order, int orderItem) {
        itemLinks.add(new ReconciliationContext.ItemLink(invoice.items().get(item).id(),
                order.items().get(orderItem).id()));
    }

    void pay(Payment payment, Invoice invoice) {
        pay(payment, invoice, payment.amount().toPlainString());
    }

    void pay(Payment payment, Invoice invoice, String allocated) {
        paymentLinks.add(new ReconciliationContext.PaymentLink(payment.id(), invoice.id(), dec(allocated)));
    }

    ReconciliationContext context() {
        return new ReconciliationContext(TODAY, new RecordsSnapshot(invoices, orders, payments), orderLinks,
                itemLinks, paymentLinks,
                Map.of(supplier, "12345678000195", supplierBranch, "12345678000276", otherSupplier,
                        "99999999000191"),
                Map.of(company, "11222333000181", otherCompany, "11222333000262"), danfes);
    }

    List<FindingCandidate> find(RuleCode code) {
        return find(code, RuleSettings.defaultOf(code));
    }

    List<FindingCandidate> find(RuleCode code, RuleSettings settings) {
        return Rules.all().stream()
                .filter(rule -> rule.code() == code)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Regra sem implementação: " + code))
                .evaluate(context(), settings);
    }
}
