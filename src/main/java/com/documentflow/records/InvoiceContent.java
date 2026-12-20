package com.documentflow.records;

import com.documentflow.shared.taxid.AccessKey;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Os dados de uma nota, já normalizados (docs/DATABASE.md, seção 5). Os valores ficam sempre com a
 * mesma quantidade de casas do banco e os itens em ordem, então {@code equals} diz se duas versões
 * da mesma nota têm o mesmo conteúdo.
 *
 * @param orderReference pedido informado para a nota toda; cada item também pode ter o seu
 */
public record InvoiceContent(AccessKey accessKey, int series, int number, Instant issuedAt,
        BigDecimal productsAmount, BigDecimal totalAmount, String orderReference, String authorizationProtocol,
        List<Item> items, List<Installment> installments) {

    public InvoiceContent {
        productsAmount = money(productsAmount);
        totalAmount = money(totalAmount);
        items = items.stream().sorted(Comparator.comparingInt(Item::lineNumber)).toList();
        installments = List.copyOf(installments);
    }

    /**
     * @param discountAmount     desconto do item (vDesc), zero se não houver; nulo numa nota gravada antes de
     *                           o desconto ser lido
     * @param inProductsTotal    falso para brinde e para serviço, que não somam em {@code productsAmount}
     * @param orderLineReference linha do pedido a que o item atende, se o fornecedor informou
     */
    public record Item(int lineNumber, String supplierCode, String gtin, String description, String ncm, String cfop,
            String unit, BigDecimal quantity, BigDecimal unitPrice, BigDecimal totalAmount, boolean inProductsTotal,
            String orderReference, Integer orderLineReference, BigDecimal discountAmount) {

        public Item {
            discountAmount = discountAmount == null ? null : money(discountAmount);
            quantity = quantity.setScale(4);
            unitPrice = unitPrice.setScale(10);
            totalAmount = money(totalAmount);
        }
    }

    /** Para comparar com uma versão gravada antes de o desconto ser lido. */
    InvoiceContent withoutDiscounts() {
        return new InvoiceContent(accessKey, series, number, issuedAt, productsAmount, totalAmount, orderReference,
                authorizationProtocol, items.stream()
                        .map(i -> new Item(i.lineNumber(), i.supplierCode(), i.gtin(), i.description(), i.ncm(),
                                i.cfop(), i.unit(), i.quantity(), i.unitPrice(), i.totalAmount(), i.inProductsTotal(),
                                i.orderReference(), i.orderLineReference(), null))
                        .toList(),
                installments);
    }

    /** Número e vencimento são opcionais na NF-e; a ordem na lista é a do XML. */
    public record Installment(String number, LocalDate dueDate, BigDecimal amount) {

        public Installment {
            amount = money(amount);
        }
    }

    /** Sem arredondar: um valor com mais casas do que o banco guarda é erro de quem chama. */
    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2);
    }
}
