package com.documentflow.records;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Os dados de um pedido de compra, já normalizados (docs/DATABASE.md, seção 5). Os valores ficam
 * sempre com a mesma quantidade de casas do banco e os itens em ordem, então {@code equals} diz se
 * duas versões do pedido têm o mesmo conteúdo.
 */
public record PurchaseOrderContent(String orderNumber, LocalDate issueDate, LocalDate expectedDeliveryDate,
        List<Item> items) {

    public PurchaseOrderContent {
        items = items.stream().sorted(Comparator.comparingInt(Item::lineNumber)).toList();
    }

    /** O CSV não traz o total: é a soma dos itens. */
    public BigDecimal totalAmount() {
        return items.stream().map(Item::totalAmount).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    public record Item(int lineNumber, String itemCode, String gtin, String description, String unit,
            BigDecimal quantity, BigDecimal unitPrice) {

        public Item {
            quantity = quantity.setScale(4);
            unitPrice = unitPrice.setScale(10);
        }

        /** Quantidade vezes preço, arredondado para centavos com a metade para cima. */
        public BigDecimal totalAmount() {
            return quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
        }
    }
}
