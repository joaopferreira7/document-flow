package com.documentflow.ingestion.parser.nfe;

import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.Normalizer;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.records.InvoiceContent;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.Cpf;
import com.documentflow.shared.taxid.TaxId;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * NF-e autorizada ({@code nfeProc}, leiaute 4.00). Exige o que o leiaute oficial garante e tolera o que
 * ele deixa opcional. São quatro conferências: o XML é legível; a nota está no escopo; os campos estão
 * preenchidos; os dados concordam entre si. A primeira que falhar encerra a leitura, com todos os
 * problemas que encontrou.
 */
@Component
class NfeParser implements DocumentParser {

    private static final XmlShape NFE = new XmlShape();

    private static final XmlField ID = NFE.field("NFe/infNFe/@Id", "chave de acesso");
    private static final XmlField STATE = NFE.field("NFe/infNFe/ide/cUF", "UF do emitente");
    private static final XmlField NUMERIC_CODE = NFE.field("NFe/infNFe/ide/cNF", "código numérico da chave");
    private static final XmlField MODEL = NFE.field("NFe/infNFe/ide/mod", "modelo");
    private static final XmlField SERIES = NFE.field("NFe/infNFe/ide/serie", "série");
    private static final XmlField NUMBER = NFE.field("NFe/infNFe/ide/nNF", "número da nota");
    private static final XmlField ISSUED_AT = NFE.field("NFe/infNFe/ide/dhEmi", "data de emissão");
    private static final XmlField OPERATION = NFE.field("NFe/infNFe/ide/tpNF", "tipo da operação");
    private static final XmlField EMISSION = NFE.field("NFe/infNFe/ide/tpEmis", "forma de emissão");
    private static final XmlField CHECK_DIGIT = NFE.field("NFe/infNFe/ide/cDV", "dígito verificador da chave");
    private static final XmlField ENVIRONMENT = NFE.field("NFe/infNFe/ide/tpAmb", "ambiente");
    private static final XmlField PURPOSE = NFE.field("NFe/infNFe/ide/finNFe", "finalidade");
    private static final XmlField ISSUER_CNPJ = NFE.field("NFe/infNFe/emit/CNPJ", "CNPJ do emitente");
    private static final XmlField ISSUER_CPF = NFE.field("NFe/infNFe/emit/CPF", "CPF do emitente");
    private static final XmlField ISSUER_NAME = NFE.field("NFe/infNFe/emit/xNome", "nome do emitente");
    private static final XmlField RECIPIENT_CNPJ = NFE.field("NFe/infNFe/dest/CNPJ", "CNPJ do destinatário");
    private static final XmlField RECIPIENT_CPF = NFE.field("NFe/infNFe/dest/CPF", "CPF do destinatário");
    private static final XmlField RECIPIENT_FOREIGN_ID =
            NFE.field("NFe/infNFe/dest/idEstrangeiro", "documento do destinatário estrangeiro");
    private static final XmlField PRODUCTS_AMOUNT =
            NFE.field("NFe/infNFe/total/ICMSTot/vProd", "total dos produtos");
    private static final XmlField TOTAL_AMOUNT = NFE.field("NFe/infNFe/total/ICMSTot/vNF", "total da nota");
    private static final XmlField ORDER = NFE.field("NFe/infNFe/compra/xPed", "número do pedido");
    private static final XmlField AUTHORIZED_KEY =
            NFE.field("protNFe/infProt/chNFe", "chave de acesso no protocolo");
    private static final XmlField PROTOCOL = NFE.field("protNFe/infProt/nProt", "protocolo de autorização");
    private static final XmlField AUTHORIZATION = NFE.field("protNFe/infProt/cStat", "situação da autorização");

    private static final XmlShape ITEM = NFE.repeated("NFe/infNFe/det", 990);

    private static final XmlField ITEM_NUMBER = ITEM.field("@nItem", "número do item");
    private static final XmlField ITEM_CODE = ITEM.field("prod/cProd", "código do produto");
    private static final XmlField ITEM_GTIN = ITEM.field("prod/cEAN", "código de barras");
    private static final XmlField ITEM_DESCRIPTION = ITEM.field("prod/xProd", "descrição do produto");
    private static final XmlField ITEM_NCM = ITEM.field("prod/NCM", "classificação fiscal");
    private static final XmlField ITEM_CFOP = ITEM.field("prod/CFOP", "código da operação");
    private static final XmlField ITEM_UNIT = ITEM.field("prod/uCom", "unidade");
    private static final XmlField ITEM_QUANTITY = ITEM.field("prod/qCom", "quantidade");
    private static final XmlField ITEM_UNIT_PRICE = ITEM.field("prod/vUnCom", "valor unitário");
    private static final XmlField ITEM_AMOUNT = ITEM.field("prod/vProd", "valor do item");
    private static final XmlField ITEM_DISCOUNT = ITEM.field("prod/vDesc", "desconto do item");
    private static final XmlField ITEM_IN_TOTAL = ITEM.field("prod/indTot", "indicador de soma no total");
    private static final XmlField ITEM_ORDER = ITEM.field("prod/xPed", "número do pedido");
    private static final XmlField ITEM_ORDER_LINE = ITEM.field("prod/nItemPed", "item do pedido");
    private static final XmlField ITEM_SERVICE_TAX = ITEM.field("imposto/ISSQN", "imposto sobre serviço");

    private static final XmlShape INSTALLMENT = NFE.repeated("NFe/infNFe/cobr/dup", 120);

    private static final XmlField INSTALLMENT_NUMBER = INSTALLMENT.field("nDup", "número da parcela");
    private static final XmlField INSTALLMENT_DUE_DATE = INSTALLMENT.field("dVenc", "vencimento da parcela");
    private static final XmlField INSTALLMENT_AMOUNT = INSTALLMENT.field("vDup", "valor da parcela");

    private final boolean acceptTestEnvironment;

    NfeParser(@Value("${documentflow.ingestion.accept-test-environment:false}") boolean acceptTestEnvironment) {
        this.acceptTestEnvironment = acceptTestEnvironment;
    }

    @Override
    public DocumentType type() {
        return DocumentType.NFE;
    }

    @Override
    public String version() {
        return "nfe-2";
    }

    @Override
    public ParseResult parse(InputStream content) {
        XmlGroup nfe;
        try {
            nfe = XmlReader.read(content, "nfeProc", NFE);
        } catch (UnreadableXml e) {
            return e.rejected();
        }
        Issues issues = new Issues();
        Fields f = new Fields(nfe, issues);
        checkScope(f, issues);
        if (!issues.isEmpty()) {
            return issues.rejected();
        }

        AccessKey key = f.required(ID, NfeParser::keyOf);
        String state = f.required(STATE, Values.matching("[0-9]{2}"));
        Integer series = f.required(SERIES, Values.integer(0, 999));
        Integer number = f.required(NUMBER, Values.integer(1, 999_999_999));
        OffsetDateTime issuedAt = f.required(ISSUED_AT, Values::dateTime);
        String emission = f.required(EMISSION, Values.matching("[0-9]"));
        String numericCode = f.required(NUMERIC_CODE, Values.matching("[0-9]{8}"));
        String checkDigit = f.required(CHECK_DIGIT, Values.matching("[0-9]"));
        TaxId issuer = f.text(ISSUER_CNPJ) == null && f.text(ISSUER_CPF) != null
                ? f.required(ISSUER_CPF, Cpf::new)
                : f.required(ISSUER_CNPJ, Cnpj::new);
        String issuerName = f.required(ISSUER_NAME, Values.text(60));
        Cnpj recipient = f.required(RECIPIENT_CNPJ, Cnpj::new);
        List<InvoiceContent.Item> items = items(nfe, issues);
        BigDecimal productsAmount = f.required(PRODUCTS_AMOUNT, Values::money);
        BigDecimal totalAmount = f.required(TOTAL_AMOUNT, Values::money);
        List<InvoiceContent.Installment> installments = installments(nfe, issues);
        String order = f.optional(ORDER, Values.orderNumber(60));
        String authorizedKey = f.required(AUTHORIZED_KEY, Values.text(44));
        String protocol = f.required(PROTOCOL, Values.PROTOCOL);
        f.mustExist(MODEL, PURPOSE, OPERATION, ENVIRONMENT, AUTHORIZATION);
        if (!issues.isEmpty()) {
            return issues.rejected();
        }

        // nas séries 890 a 899 (nota avulsa) o CNPJ da chave é o da SEFAZ, e não o do emitente
        String issuerInKey = series >= 890 && series <= 899 ? key.issuer() : zeroPadded(issuer.value(), 14);
        String expectedKey = state + zeroPadded(issuedAt.getYear() % 100, 2)
                + zeroPadded(issuedAt.getMonthValue(), 2) + issuerInKey + AccessKey.MODEL_NFE
                + zeroPadded(series, 3) + zeroPadded(number, 9) + emission + numericCode + checkDigit;
        if (!key.value().equals(expectedKey)) {
            issues.add("ACCESS_KEY_MISMATCH", ID.path(), null,
                    "A chave de acesso não corresponde aos dados da nota.");
        }
        if (!key.value().equals(authorizedKey)) {
            issues.add("PROTOCOL_MISMATCH", AUTHORIZED_KEY.path(), null,
                    "O protocolo de autorização é de outra nota.");
        }
        checkItems(items, productsAmount, issues);
        if (!issues.isEmpty()) {
            return issues.rejected();
        }
        return new ParseResult.Invoice(issuer, issuerName, recipient, new InvoiceContent(key, series, number,
                issuedAt.toInstant(), productsAmount, totalAmount, order, protocol, items, installments));
    }

    /** O que o produto não trata (docs/PRODUCT.md, seção 5). Campo ausente aparece na leitura, não aqui. */
    private void checkScope(Fields f, Issues issues) {
        if (f.differs(MODEL, AccessKey.MODEL_NFE)) {
            issues.add("UNSUPPORTED_MODEL", MODEL.path(), null,
                    "Só NF-e (modelo 55) é aceita; NFC-e e outros modelos, não.");
        } else if (f.differs(PURPOSE, "1")) {
            issues.add("UNSUPPORTED_PURPOSE", PURPOSE.path(), null, switch (f.text(PURPOSE)) {
                case "2" -> "Nota complementar não é aceita.";
                case "3" -> "Nota de ajuste não é aceita.";
                case "4" -> "Nota de devolução não é aceita.";
                default -> "Só nota de finalidade normal é aceita.";
            });
        } else if (f.differs(OPERATION, "1")) {
            issues.add("INBOUND_INVOICE", OPERATION.path(), null,
                    "Nota de entrada não é aceita: nela quem emite é o comprador, e não o fornecedor.");
        } else if (f.differs(ENVIRONMENT, "1") && !acceptTestEnvironment) {
            issues.add("TEST_ENVIRONMENT", ENVIRONMENT.path(), null,
                    "A nota é do ambiente de homologação e não tem valor fiscal.");
        } else if (f.differs(AUTHORIZATION, "100", "150")) {
            issues.add("NOT_AUTHORIZED", AUTHORIZATION.path(), null, "A nota não foi autorizada pela SEFAZ.");
        } else if (f.text(RECIPIENT_CNPJ) == null && (f.has(RECIPIENT_CPF) || f.has(RECIPIENT_FOREIGN_ID))) {
            issues.add("RECIPIENT_NOT_COMPANY", RECIPIENT_CNPJ.path(), null,
                    "A nota não é para uma empresa: o destinatário não tem CNPJ.");
        }
    }

    private static List<InvoiceContent.Item> items(XmlGroup nfe, Issues issues) {
        List<XmlGroup> groups = nfe.groups(ITEM.path());
        if (groups.isEmpty()) {
            issues.add("MISSING_FIELD", ITEM.path(), null, "A nota não tem itens (det).");
        }
        List<InvoiceContent.Item> items = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            Fields f = new Fields(groups.get(i), issues, ITEM.path(), "item " + (i + 1), i + 1);
            Integer number = f.required(ITEM_NUMBER, Values.integer(1, 990));
            String code = f.required(ITEM_CODE, Values.text(60));
            String gtin = f.optional(ITEM_GTIN, Normalizer::gtin);
            String description = f.required(ITEM_DESCRIPTION, Values.text(120));
            String ncm = f.required(ITEM_NCM, Values.matching("[0-9]{2}|[0-9]{8}"));
            String cfop = f.required(ITEM_CFOP, Values.matching("[0-9]{4}"));
            String unit = f.required(ITEM_UNIT, Values::unit);
            BigDecimal quantity = f.required(ITEM_QUANTITY, Values::quantity);
            BigDecimal unitPrice = f.required(ITEM_UNIT_PRICE, Values::unitPrice);
            BigDecimal amount = f.required(ITEM_AMOUNT, Values::money);
            BigDecimal discount = f.optional(ITEM_DISCOUNT, Values::money);
            String inTotal = f.required(ITEM_IN_TOTAL, Values.matching("[01]"));
            String order = f.optional(ITEM_ORDER, Values.orderNumber(15));
            Integer orderLine = f.optional(ITEM_ORDER_LINE, Values.integer(0, 999_999));
            if (f.complete()) {
                items.add(new InvoiceContent.Item(number, code, gtin, description, ncm, cfop, unit, quantity,
                        unitPrice, amount, inTotal.equals("1") && !f.has(ITEM_SERVICE_TAX), order, orderLine,
                        discount == null ? BigDecimal.ZERO : discount));
            }
        }
        return items;
    }

    private static List<InvoiceContent.Installment> installments(XmlGroup nfe, Issues issues) {
        List<XmlGroup> groups = nfe.groups(INSTALLMENT.path());
        List<InvoiceContent.Installment> installments = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            Fields f = new Fields(groups.get(i), issues, INSTALLMENT.path(), "parcela " + (i + 1), null);
            String number = f.optional(INSTALLMENT_NUMBER, Values.text(60));
            LocalDate dueDate = f.optional(INSTALLMENT_DUE_DATE, Values::date);
            BigDecimal amount = f.required(INSTALLMENT_AMOUNT, Values::money);
            if (f.complete()) {
                installments.add(new InvoiceContent.Installment(number, dueDate, amount));
            }
        }
        return installments;
    }

    /** A soma tem de ser exata, como na regra 564 da SEFAZ: brinde e serviço não entram nela. */
    private static void checkItems(List<InvoiceContent.Item> items, BigDecimal productsAmount, Issues issues) {
        Set<Integer> numbers = new HashSet<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 0; i < items.size(); i++) {
            InvoiceContent.Item item = items.get(i);
            if (!numbers.add(item.lineNumber())) {
                issues.add("DUPLICATED_ITEM", ITEM.path() + "/" + ITEM_NUMBER.path(), i + 1,
                        "O número de item " + item.lineNumber() + " aparece mais de uma vez.");
            }
            if (item.inProductsTotal()) {
                sum = sum.add(item.totalAmount());
            }
        }
        if (sum.compareTo(productsAmount) != 0) {
            issues.add("ITEMS_TOTAL_MISMATCH", PRODUCTS_AMOUNT.path(), null,
                    "A soma dos itens não é igual ao total dos produtos da nota.");
        }
    }

    private static AccessKey keyOf(String id) {
        if (!id.startsWith("NFe")) {
            throw new IllegalArgumentException("Id sem o prefixo NFe");
        }
        return new AccessKey(id.substring(3));
    }

    private static String zeroPadded(int value, int length) {
        return zeroPadded(Integer.toString(value), length);
    }

    private static String zeroPadded(String value, int length) {
        return "0".repeat(length - value.length()) + value;
    }
}
