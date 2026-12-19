package com.documentflow.support;

import java.nio.charset.StandardCharsets;

/**
 * NF-e e cancelamentos inventados para os testes. A chave de acesso é montada aqui, sem o código da
 * aplicação: um erro no cálculo dela não pode se esconder atrás do mesmo erro no teste.
 */
public final class NfeXml {

    public static final String SUPPLIER = "12345678000195";
    public static final String SUPPLIER_NAME = "Fornecedor Exemplo Ltda";
    public static final String CPF = "12345678909";

    private static final String NAMESPACE = "http://www.portalfiscal.inf.br/nfe";

    private String issuer = SUPPLIER;
    private String issuerName = SUPPLIER_NAME;
    private String issuerInKey;
    private String recipient = "11222333000181";
    private int series = 1;
    private int number = 1042;
    private String issuedAt = "2026-09-10T10:15:00-03:00";
    private String items = item(1, "10.0000", "5.5000000000", "55.00") + item(2, "2.0000", "22.5000000000", "45.00");
    private String productsAmount = "100.00";
    private String totalAmount = "100.00";
    private String installments = installment("001", "2026-10-10", "60.00") + installment("002", "2026-11-10", "40.00");
    private String order = "PC-1001";
    private String comment = "";

    /** CPF se tiver 11 dígitos. */
    public NfeXml issuer(String taxId, String name) {
        this.issuer = taxId;
        this.issuerName = name;
        return this;
    }

    /** Para a nota avulsa, em que a chave leva o CNPJ da SEFAZ. */
    public NfeXml issuerInKey(String taxId) {
        this.issuerInKey = taxId;
        return this;
    }

    public NfeXml recipient(String cnpj) {
        this.recipient = cnpj;
        return this;
    }

    public NfeXml series(int series) {
        this.series = series;
        return this;
    }

    public NfeXml number(int number) {
        this.number = number;
        return this;
    }

    public NfeXml issuedAt(String issuedAt) {
        this.issuedAt = issuedAt;
        return this;
    }

    public NfeXml items(String productsAmount, String... items) {
        this.productsAmount = productsAmount;
        this.items = String.join("", items);
        return this;
    }

    public NfeXml total(String totalAmount) {
        this.totalAmount = totalAmount;
        return this;
    }

    public NfeXml installments(String... installments) {
        this.installments = String.join("", installments);
        return this;
    }

    public NfeXml order(String order) {
        this.order = order;
        return this;
    }

    /** Texto livre que a importação não lê: muda o arquivo sem mudar a nota. */
    public NfeXml comment(String comment) {
        this.comment = comment;
        return this;
    }

    public static String item(int number, String quantity, String unitPrice, String total) {
        return "<det nItem=\"" + number + "\"><prod><cProd>P-" + number + "</cProd><cEAN>7890000000017</cEAN>"
                + "<xProd>Produto " + number + "</xProd><NCM>73181500</NCM><CFOP>5102</CFOP><uCom>UN</uCom><qCom>"
                + quantity + "</qCom><vUnCom>" + unitPrice + "</vUnCom><vProd>" + total + "</vProd>"
                + "<uTrib>UN</uTrib><qTrib>" + quantity + "</qTrib><vUnTrib>" + unitPrice + "</vUnTrib>"
                + "<indTot>1</indTot><xPed>PC-1001</xPed><nItemPed>" + number + "</nItemPed></prod>"
                + "<imposto><ICMS><ICMS40><orig>0</orig><CST>41</CST></ICMS40></ICMS></imposto></det>";
    }

    public static String installment(String number, String dueDate, String amount) {
        return "<dup><nDup>" + number + "</nDup><dVenc>" + dueDate + "</dVenc><vDup>" + amount + "</vDup></dup>";
    }

    public String key() {
        String inKey = issuerInKey == null ? issuer : issuerInKey;
        String withoutDigit = "35" + issuedAt.substring(2, 4) + issuedAt.substring(5, 7)
                + "0".repeat(14 - inKey.length()) + inKey + "55" + String.format("%03d%09d", series, number)
                + "1" + "87654321";
        int sum = 0;
        for (int i = 0; i < 43; i++) {
            // o último caractere tem peso 2, o penúltimo 3... até 9, e recomeça
            sum += (withoutDigit.charAt(42 - i) - '0') * (2 + i % 8);
        }
        int digit = 11 - sum % 11;
        return withoutDigit + (digit > 9 ? 0 : digit);
    }

    public String xml() {
        String key = key();
        String issuerTag = issuer.length() == 11 ? "CPF" : "CNPJ";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><nfeProc versao=\"4.00\" xmlns=\"" + NAMESPACE + "\">"
                + "<NFe xmlns=\"" + NAMESPACE + "\"><infNFe Id=\"NFe" + key + "\" versao=\"4.00\">"
                + "<ide><cUF>35</cUF><cNF>87654321</cNF><natOp>Venda</natOp><mod>55</mod><serie>" + series
                + "</serie><nNF>" + number + "</nNF><dhEmi>" + issuedAt + "</dhEmi><tpNF>1</tpNF><tpEmis>1</tpEmis>"
                + "<cDV>" + key.charAt(43) + "</cDV><tpAmb>1</tpAmb><finNFe>1</finNFe></ide>"
                + "<emit><" + issuerTag + ">" + issuer + "</" + issuerTag + "><xNome>" + issuerName + "</xNome></emit>"
                + "<dest><CNPJ>" + recipient + "</CNPJ><xNome>Empresa Exemplo Ltda</xNome></dest>" + items
                + "<total><ICMSTot><vProd>" + productsAmount + "</vProd><vNF>" + totalAmount + "</vNF></ICMSTot></total>"
                + "<cobr>" + installments + "</cobr><infAdic><infCpl>" + comment + "</infCpl></infAdic>"
                + "<compra><xPed>" + order + "</xPed></compra></infNFe>"
                + "<Signature xmlns=\"http://www.w3.org/2000/09/xmldsig#\"><SignatureValue>AAAA</SignatureValue>"
                + "</Signature></NFe><protNFe versao=\"4.00\"><infProt><tpAmb>1</tpAmb><chNFe>" + key
                + "</chNFe><nProt>135260000001042</nProt><cStat>100</cStat></infProt></protNFe></nfeProc>";
    }

    public byte[] bytes() {
        return xml().getBytes(StandardCharsets.UTF_8);
    }

    /** Cancelamento registrado da nota com esta chave. */
    public static String cancellation(String key) {
        return cancellation(key, "135260000009999");
    }

    public static String cancellation(String key, String protocol) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><procEventoNFe versao=\"1.00\" xmlns=\"" + NAMESPACE + "\">"
                + "<evento versao=\"1.00\"><infEvento><tpAmb>1</tpAmb><chNFe>" + key + "</chNFe>"
                + "<dhEvento>2026-09-11T09:00:00-03:00</dhEvento><tpEvento>110111</tpEvento></infEvento></evento>"
                + "<retEvento versao=\"1.00\"><infEvento><tpAmb>1</tpAmb><cStat>135</cStat><chNFe>" + key + "</chNFe>"
                + "<tpEvento>110111</tpEvento><dhRegEvento>2026-09-11T09:00:05-03:00</dhRegEvento><nProt>" + protocol
                + "</nProt></infEvento></retEvento></procEventoNFe>";
    }

    /** Troca um trecho do XML e reclama se ele não existe, para o teste não passar sem testar nada. */
    public static String replace(String xml, String from, String to) {
        if (!xml.contains(from)) {
            throw new IllegalArgumentException("Trecho não encontrado: " + from);
        }
        return xml.replace(from, to);
    }
}
