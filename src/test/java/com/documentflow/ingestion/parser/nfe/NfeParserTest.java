package com.documentflow.ingestion.parser.nfe;

import static com.documentflow.support.NfeXml.installment;
import static com.documentflow.support.NfeXml.item;
import static com.documentflow.support.NfeXml.replace;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.documentflow.document.DocumentIssue;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.records.InvoiceContent;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.Cpf;
import com.documentflow.support.NfeXml;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class NfeParserTest {

    private static final String INF_NFE = "NFe/infNFe/";

    private final NfeParser parser = new NfeParser(false);

    @Nested
    class ReadsAndNormalizes {

        @Test
        void aCompleteInvoice() {
            var invoice = fixture("nota.xml");

            assertThat(invoice.issuer()).isEqualTo(new Cnpj("12345678000195"));
            assertThat(invoice.issuerName()).isEqualTo("Fornecedor Exemplo Ltda");
            assertThat(invoice.recipient()).isEqualTo(new Cnpj("12ABC34501DE35"));
            var content = invoice.content();
            assertThat(content.accessKey().value()).isEqualTo("35260912345678000195550010000010421202609103");
            assertThat(content.series()).isEqualTo(1);
            assertThat(content.number()).isEqualTo(1042);
            assertThat(content.issuedAt()).isEqualTo(Instant.parse("2026-09-10T13:15:00Z"));
            assertThat(content.productsAmount()).isEqualTo("995.00");
            assertThat(content.totalAmount()).isEqualTo("1000.00");
            assertThat(content.orderReference()).isEqualTo("PC-2026-0042");
            assertThat(content.authorizationProtocol()).isEqualTo("135260000001042");
            assertThat(content.items()).containsExactly(
                    new InvoiceContent.Item(1, "PAR-M8", "7890000000017", "Parafuso sextavado M8 x 40 mm", "73181500",
                            "5102", "UN", new BigDecimal("1000"), new BigDecimal("0.35"), new BigDecimal("350"), true,
                            "PC-2026-0042", 1, BigDecimal.ZERO),
                    new InvoiceContent.Item(2, "LUV-G", null, "Luva de proteção nitrílica tamanho G", "40151900",
                            "5102", "UN", new BigDecimal("50"), new BigDecimal("12.9"), new BigDecimal("645"), true,
                            "PC-2026-0042", 2, BigDecimal.ZERO),
                    new InvoiceContent.Item(3, "CAT-26", null, "Catálogo de produtos (brinde)", "49111090",
                            "5102", "UN", BigDecimal.ONE, new BigDecimal("5"), new BigDecimal("5"), false, null, null,
                            BigDecimal.ZERO));
            assertThat(content.installments()).containsExactly(
                    new InvoiceContent.Installment("001", LocalDate.of(2026, 10, 10), new BigDecimal("500")),
                    new InvoiceContent.Installment("002", LocalDate.of(2026, 11, 10), new BigDecimal("500")));
        }

        @Test
        void theDiscountOfAnItemIsRead() {
            var discounted = replace(item(1, "10", "5.5", "55.00"), "</vProd>", "</vProd><vDesc>5.00</vDesc>");

            var content = invoice(new NfeXml().items("55.00", discounted).xml()).content();

            assertThat(content.items().getFirst().discountAmount()).isEqualTo("5.00");
        }

        @Test
        void aSupplierWithAnAlphanumericCnpj() {
            var invoice = fixture("nota-fornecedor-cnpj-alfanumerico.xml");

            assertThat(invoice.issuer()).isEqualTo(new Cnpj("1A2B3C4D000179"));
            assertThat(invoice.content().accessKey().issuer()).isEqualTo("1A2B3C4D000179");
        }

        @Test
        void aSupplierThatIsAPerson() {
            var invoice = fixture("nota-produtor-rural-cpf.xml");

            assertThat(invoice.issuer()).isEqualTo(new Cpf("12345678909"));
            assertThat(invoice.content().accessKey().issuer()).isEqualTo("00012345678909");
            assertThat(invoice.content().orderReference()).isNull();
            assertThat(invoice.content().installments()).isEmpty();
        }

        /** O serviço entra no total da nota, mas não no total dos produtos. */
        @Test
        void anInvoiceThatAlsoHasAService() {
            var content = fixture("nota-com-servico.xml").content();

            assertThat(content.productsAmount()).isEqualTo("900.00");
            assertThat(content.totalAmount()).isEqualTo("1050.00");
            assertThat(content.items()).extracting(InvoiceContent.Item::inProductsTotal).containsExactly(true, false);
            assertThat(content.items().get(1).ncm()).isEqualTo("00");
        }

        @Test
        void textsUnitsAndOrderNumbers() {
            String item = replace(item(1, "10", "5.5", "55.00"), "<uCom>UN</uCom>", "<uCom>Und</uCom>");
            item = replace(item, "Produto 1", "Caf&#xE9;\n   torrado &amp;&#160;moído");

            var content = invoice(new NfeXml().order("  pc  0007 ").items("55.00", item).xml()).content();

            assertThat(content.orderReference()).isEqualTo("PC 0007");
            assertThat(content.items().getFirst().unit()).isEqualTo("UN");
            assertThat(content.items().getFirst().description()).isEqualTo("Café torrado & moído");
        }

        @Test
        void itemsInTheOrderOfTheirNumbers() {
            var content = invoice(new NfeXml()
                    .items("3.00", item(2, "1", "2", "2.00"), item(1, "1", "1", "1.00")).xml()).content();

            assertThat(content.items()).extracting(InvoiceContent.Item::lineNumber).containsExactly(1, 2);
        }

        @Test
        void installmentsWithoutNumberOrDueDateAndWithRepeatedNumbers() {
            var content = invoice(new NfeXml().installments(installment("001", "2026-10-10", "50.00"),
                    installment("001", "2026-11-10", "30.00"), "<dup><vDup>20.00</vDup></dup>").xml()).content();

            assertThat(content.installments()).extracting(InvoiceContent.Installment::number)
                    .containsExactly("001", "001", null);
            assertThat(content.installments().getLast().dueDate()).isNull();
        }

        /** Na nota avulsa, emitida pela SEFAZ a pedido do fornecedor, a chave leva o CNPJ da SEFAZ. */
        @Test
        void theKeyOfASeparateInvoiceIssuedByTheTaxAuthority() {
            var xml = new NfeXml().issuer(NfeXml.CPF, "Produtor").issuerInKey("11444777000161");

            assertThat(invoice(xml.series(890).xml()).issuer()).isEqualTo(new Cpf(NfeXml.CPF));
            assertOnly(xml.series(889).xml(), "ACCESS_KEY_MISMATCH", INF_NFE + "@Id", null);
        }

        @Test
        void anAuthorizationGivenAfterTheDeadline() {
            invoice(replace(valid(), "<cStat>100</cStat>", "<cStat>150</cStat>"));
        }

        /** O mês da chave é o do horário de quem emitiu, e não o de Greenwich nem o de Brasília. */
        @Test
        void anInvoiceIssuedInTheLastMinutesOfTheMonth() {
            var content = invoice(new NfeXml().issuedAt("2026-09-30T23:59:59-05:00").xml()).content();

            assertThat(content.issuedAt()).isEqualTo(Instant.parse("2026-10-01T04:59:59Z"));
            assertThat(content.accessKey().value()).startsWith("352609");
        }

        @Test
        void theLargestValuesOfTheLayout() {
            String item = replace(item(1, "99999999999.9999", "99999999999.9999999999", "9999999999999.99"),
                    "<nItemPed>1</nItemPed>", "<nItemPed>999999</nItemPed>");

            var content = invoice(new NfeXml().series(0).number(999_999_999).items("9999999999999.99", item)
                    .total("9999999999999.99").xml()).content();

            assertThat(content.items().getFirst().unitPrice()).isEqualTo("99999999999.9999999999");
        }

        @Test
        void otherEncodingsPrefixesCommentsAndCdata() {
            String xml = replace(valid(), "encoding=\"UTF-8\"", "encoding=\"ISO-8859-1\"");
            xml = replace(xml, "xmlns=\"http://www.portalfiscal", "xmlns:n=\"http://www.portalfiscal");
            xml = replace(xml, "<xNome>" + NfeXml.SUPPLIER_NAME + "</xNome>",
                    "<xNome>Padaria<!-- comentário --> <![CDATA[São João & Cia]]></xNome>");
            xml = xml.replaceAll("<(/?)(?!n:)([A-Za-z])", "<$1n:$2").replace("<n:Signature xmlns=", "<n:Signature xmlns:n=");

            var result = parser.parse(stream(xml, StandardCharsets.ISO_8859_1));

            assertThat(result).isInstanceOfSatisfying(ParseResult.Invoice.class,
                    invoice -> assertThat(invoice.issuerName()).isEqualTo("Padaria São João & Cia"));
        }

        @Test
        void anInvoiceWithoutNamespaceOrWithFieldsFromAFutureLayout() {
            invoice(replace(valid(), " xmlns=\"http://www.portalfiscal.inf.br/nfe\"", ""));
            invoice(replace(valid(), "<tpEmis>", "<novo a=\"1\"><mod>99</mod></novo><tpEmis>"));
        }

        /** O mesmo nome em outro namespace é outra coisa. */
        @Test
        void nothingFromElementsOfOtherNamespaces() {
            invoice(replace(valid(), "<tpEmis>", "<mod xmlns=\"urn:outro\">99</mod><tpEmis>"));
        }
    }

    @Nested
    class RefusesWhatIsOutOfScope {

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "<mod>55</mod>|<mod>65</mod>|UNSUPPORTED_MODEL|NFe/infNFe/ide/mod|modelo 55",
                "<finNFe>1</finNFe>|<finNFe>2</finNFe>|UNSUPPORTED_PURPOSE|NFe/infNFe/ide/finNFe|complementar",
                "<finNFe>1</finNFe>|<finNFe>3</finNFe>|UNSUPPORTED_PURPOSE|NFe/infNFe/ide/finNFe|ajuste",
                "<finNFe>1</finNFe>|<finNFe>4</finNFe>|UNSUPPORTED_PURPOSE|NFe/infNFe/ide/finNFe|devolução",
                "<finNFe>1</finNFe>|<finNFe>6</finNFe>|UNSUPPORTED_PURPOSE|NFe/infNFe/ide/finNFe|finalidade normal",
                "<tpNF>1</tpNF>|<tpNF>0</tpNF>|INBOUND_INVOICE|NFe/infNFe/ide/tpNF|entrada",
                "<tpAmb>1</tpAmb><finNFe>|<tpAmb>2</tpAmb><finNFe>|TEST_ENVIRONMENT|NFe/infNFe/ide/tpAmb|homologação",
                "<cStat>100</cStat>|<cStat>302</cStat>|NOT_AUTHORIZED|protNFe/infProt/cStat|SEFAZ",
                "<dest><CNPJ>11222333000181</CNPJ>|<dest><CPF>12345678909</CPF>|RECIPIENT_NOT_COMPANY|"
                        + "NFe/infNFe/dest/CNPJ|CNPJ",
                "<dest><CNPJ>11222333000181</CNPJ>|<dest><idEstrangeiro/>|RECIPIENT_NOT_COMPANY|"
                        + "NFe/infNFe/dest/CNPJ|CNPJ"})
        void withOneReason(String from, String to, String code, String field, String mention) {
            // um campo vazio a mais não aparece: preenchê-lo não faria a nota ser aceita
            String xml = replace(replace(valid(), from, to), "<uCom>UN</uCom>", "<uCom/>");

            assertOnly(xml, code, field, null);
            assertThat(issues(xml).getFirst().message()).contains(mention);
        }

        @Test
        void unlessItIsATestEnvironmentAndTheConfigurationAcceptsIt() {
            String xml = replace(valid(), "<tpAmb>1</tpAmb>", "<tpAmb>2</tpAmb>");

            assertThat(new NfeParser(true).parse(stream(xml, StandardCharsets.UTF_8)))
                    .isInstanceOf(ParseResult.Invoice.class);
        }
    }

    @Nested
    class ListsEveryProblem {

        @Test
        void allMissingFieldsAtOnce() {
            var issues = issues("<nfeProc xmlns=\"http://www.portalfiscal.inf.br/nfe\"/>");

            assertThat(issues).extracting(DocumentIssue::code).containsOnly("MISSING_FIELD");
            assertThat(issues).extracting(DocumentIssue::field).containsExactlyInAnyOrder(
                    INF_NFE + "@Id", INF_NFE + "ide/cUF", INF_NFE + "ide/cNF", INF_NFE + "ide/mod",
                    INF_NFE + "ide/serie", INF_NFE + "ide/nNF", INF_NFE + "ide/dhEmi", INF_NFE + "ide/tpNF",
                    INF_NFE + "ide/tpEmis", INF_NFE + "ide/cDV", INF_NFE + "ide/tpAmb", INF_NFE + "ide/finNFe",
                    INF_NFE + "emit/CNPJ", INF_NFE + "emit/xNome", INF_NFE + "dest/CNPJ", INF_NFE + "det",
                    INF_NFE + "total/ICMSTot/vProd", INF_NFE + "total/ICMSTot/vNF", "protNFe/infProt/chNFe",
                    "protNFe/infProt/nProt", "protNFe/infProt/cStat");
            assertThat(issues).extracting(DocumentIssue::message)
                    .contains("Falta o campo obrigatório número da nota (nNF).", "A nota não tem itens (det).");
        }

        @Test
        void sayingInWhichItemOrInstallmentEachOneIs() {
            String xml = new NfeXml()
                    .items("2.00", item(1, "1", "1", "1.00"), replace(item(2, "-5", "1,5", "1.00"), "P-2", ""))
                    .installments(installment("001", "2026-02-30", "")).xml();

            assertThat(issues(xml)).containsExactly(
                    new DocumentIssue("MISSING_FIELD", INF_NFE + "det/prod/cProd", 2,
                            "Falta o campo obrigatório código do produto (cProd, item 2)."),
                    new DocumentIssue("INVALID_FIELD", INF_NFE + "det/prod/qCom", 2,
                            "Valor inválido no campo quantidade (qCom, item 2)."),
                    new DocumentIssue("INVALID_FIELD", INF_NFE + "det/prod/vUnCom", 2,
                            "Valor inválido no campo valor unitário (vUnCom, item 2)."),
                    new DocumentIssue("INVALID_FIELD", INF_NFE + "cobr/dup/dVenc", null,
                            "Valor inválido no campo vencimento da parcela (dVenc, parcela 1)."),
                    new DocumentIssue("MISSING_FIELD", INF_NFE + "cobr/dup/vDup", null,
                            "Falta o campo obrigatório valor da parcela (vDup, parcela 1)."));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "<serie>1</serie>|<serie>1000</serie>|ide/serie",
                "<nNF>1042</nNF>|<nNF>0</nNF>|ide/nNF",
                "<nNF>1042</nNF>|<nNF>99999999999999999999</nNF>|ide/nNF",
                "<dhEmi>2026-09-10T10:15:00-03:00</dhEmi>|<dhEmi>2026-09-10T10:15:00</dhEmi>|ide/dhEmi",
                "<dhEmi>2026-09-10T10:15:00-03:00</dhEmi>|<dhEmi>+999999999-01-01T00:00:00Z</dhEmi>|ide/dhEmi",
                "<emit><CNPJ>12345678000195</CNPJ>|<emit><CNPJ>12345678000196</CNPJ>|emit/CNPJ",
                "<emit><CNPJ>12345678000195</CNPJ>|<emit><CPF>12345678900</CPF>|emit/CPF",
                "<dest><CNPJ>11222333000181</CNPJ>|<dest><CNPJ>11222333000182</CNPJ>|dest/CNPJ",
                "<vNF>100.00</vNF>|<vNF>10000000000000.00</vNF>|total/ICMSTot/vNF",
                "<vNF>100.00</vNF>|<vNF>100.001</vNF>|total/ICMSTot/vNF",
                "<vNF>100.00</vNF>|<vNF>1e2</vNF>|total/ICMSTot/vNF",
                "Id=\"NFe35|Id=\"35|@Id"})
        void invalidValues(String from, String to, String field) {
            assertOnly(replace(valid(), from, to), "INVALID_FIELD", INF_NFE + field, null);
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "nItem=\"1\"|nItem=\"991\"|@nItem",
                "<NCM>73181500</NCM>|<NCM>7318</NCM>|prod/NCM",
                "<CFOP>5102</CFOP>|<CFOP>5.102</CFOP>|prod/CFOP",
                "<indTot>1</indTot>|<indTot>2</indTot>|prod/indTot",
                "<uCom>UN</uCom>|<uCom>ßßßß</uCom>|prod/uCom",      // em maiúsculas são 8 letras
                "<nItemPed>1</nItemPed>|<nItemPed>1000000</nItemPed>|prod/nItemPed",
                "<xPed>PC-1001</xPed>|<xPed>1234567890123456</xPed>|prod/xPed"})
        void invalidItemValues(String from, String to, String field) {
            String xml = new NfeXml().items("55.00", replace(item(1, "10", "5.5", "55.00"), from, to)).xml();

            assertOnly(xml, "INVALID_FIELD", INF_NFE + "det/" + field, 1);
        }

        @Test
        void countingLengthInCharactersAndNotInJavaUnits() {
            String longest = "é".repeat(119) + "\uD83D\uDD29";
            String item = item(1, "10", "5.5", "55.00");

            assertThat(invoice(new NfeXml().items("55.00", replace(item, "Produto 1", longest)).xml())
                    .content().items().getFirst().description()).isEqualTo(longest);
            assertOnly(new NfeXml().items("55.00", replace(item, "Produto 1", longest + "x")).xml(),
                    "INVALID_FIELD", INF_NFE + "det/prod/xProd", 1);
        }

        @Test
        void withoutRepeatingTheValueThatWasRead() {
            String xml = replace(new NfeXml().issuer(NfeXml.CPF, "Pessoa").xml(), "<CPF>" + NfeXml.CPF,
                    "<CPF>12345678900");

            assertThat(issues(xml)).isNotEmpty().noneMatch(issue -> issue.message().contains("123456789"));
        }

        @Test
        void upToALimit() {
            String items = IntStream.rangeClosed(1, 990).mapToObj(n -> "<det nItem=\"" + n + "\"/>")
                    .collect(Collectors.joining());

            var issues = issues(new NfeXml().items("0.00", items).xml());

            assertThat(issues).hasSize(501);
            assertThat(issues.getLast().code()).isEqualTo("MORE_ISSUES");
            // cada item vazio tem 9 campos obrigatórios faltando
            assertThat(issues.getLast().message()).isEqualTo("Há mais 8410 problemas além dos listados.");
        }
    }

    @Nested
    class ComparesTheDataWithItself {

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "<cUF>35</cUF>|<cUF>33</cUF>",
                "<cNF>87654321</cNF>|<cNF>87654320</cNF>",
                "<serie>1</serie>|<serie>2</serie>",
                "<nNF>1042</nNF>|<nNF>1043</nNF>",
                "<dhEmi>2026-09-10|<dhEmi>2026-08-10",
                "<dhEmi>2026-09-10|<dhEmi>2025-09-10",
                "<tpEmis>1</tpEmis>|<tpEmis>9</tpEmis>",
                "<emit><CNPJ>12345678000195</CNPJ>|<emit><CNPJ>1A2B3C4D000179</CNPJ>"})
        void theKeyMustMatchTheFields(String from, String to) {
            assertOnly(replace(valid(), from, to), "ACCESS_KEY_MISMATCH", INF_NFE + "@Id", null);
        }

        @Test
        void theAuthorizationMustBeOfThisInvoice() {
            String xml = replace(valid(), "<chNFe>" + new NfeXml().key(), "<chNFe>" + new NfeXml().number(1).key());

            assertOnly(xml, "PROTOCOL_MISMATCH", "protNFe/infProt/chNFe", null);
        }

        @Test
        void theItemsMustAddUpToTheProductsTotalToTheCent() {
            assertOnly(new NfeXml().items("55.01", item(1, "10", "5.5", "55.00")).xml(),
                    "ITEMS_TOTAL_MISMATCH", INF_NFE + "total/ICMSTot/vProd", null);
        }

        @Test
        void itemNumbersCannotRepeat() {
            String xml = new NfeXml().items("3.00", item(1, "1", "1", "1.00"), item(1, "1", "2", "2.00")).xml();

            assertOnly(xml, "DUPLICATED_ITEM", INF_NFE + "det/@nItem", 2);
        }
    }

    @Nested
    class TreatsTheFileAsHostile {

        private static final String DOCTYPE = "DOCTYPE_NOT_ALLOWED";

        @Test
        void localFilesAreNotRead() {
            String xml = withDoctype("<!DOCTYPE nfeProc [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>");

            assertOnly(replace(xml, NfeXml.SUPPLIER_NAME, "&x;"), DOCTYPE, null, null);
        }

        @Test
        void externalAddressesAreNotCalled() throws IOException {
            AtomicInteger calls = new AtomicInteger();
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                calls.incrementAndGet();
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
            });
            server.start();
            try {
                String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
                assertOnly(withDoctype("<!DOCTYPE nfeProc SYSTEM \"" + url + "a.dtd\">"), DOCTYPE, null, null);
                assertOnly(withDoctype("<!DOCTYPE nfeProc [<!ENTITY % p SYSTEM \"" + url + "b.dtd\"> %p;]>"),
                        DOCTYPE, null, null);
                assertOnly(replace(withDoctype("<!DOCTYPE nfeProc [<!ENTITY x SYSTEM \"" + url + "c\">]>"),
                        NfeXml.SUPPLIER_NAME, "&x;"), DOCTYPE, null, null);
            } finally {
                server.stop(0);
            }
            assertThat(calls).hasValue(0);
        }

        @Test
        @Timeout(10)
        void entitiesThatMultiplyAreNotExpanded() {
            StringBuilder doctype = new StringBuilder("<!DOCTYPE nfeProc [<!ENTITY a0 \"ha\">");
            for (int i = 1; i <= 30; i++) {
                doctype.append("<!ENTITY a").append(i).append(" \"")
                        .append(("&a" + (i - 1) + ";").repeat(10)).append("\">");
            }

            assertOnly(replace(withDoctype(doctype.append("]>").toString()), NfeXml.SUPPLIER_NAME, "&a30;"),
                    DOCTYPE, null, null);
        }

        @Test
        void anUndeclaredEntityIsNotIgnored() {
            assertOnly(replace(valid(), NfeXml.SUPPLIER_NAME, "Fornecedor &x;"), "MALFORMED_XML", null, null);
        }

        /** O Java 21 lê e o 24 em diante recusa; em nenhum dos dois a leitura pode derrubar o worker. */
        @Test
        @Timeout(10)
        void veryDeepXmlDoesNotOverflowTheStack() {
            String xml = replace(valid(), "<tpEmis>", "<a>".repeat(100_000) + "</a>".repeat(100_000) + "<tpEmis>");

            assertThatCode(() -> parser.parse(stream(xml, StandardCharsets.UTF_8))).doesNotThrowAnyException();
        }

        @Test
        @Timeout(10)
        void theLargestAcceptedFileIsReadQuickly() {
            invoice(replace(valid(), "<tpEmis>", "<x a=\"1\">y</x>".repeat(2 * 1024 * 1024 / 14) + "<tpEmis>"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "isto não é XML", "<nfeProc>", "<nfeProc/><nfeProc/>", "<nfeProc/>lixo",
                "<nfeProc><a></b></nfeProc>", "<?xml version=\"1.0\" encoding=\"inexistente\"?><nfeProc/>"})
        void brokenXml(String xml) {
            assertOnly(xml, "MALFORMED_XML", null, null);
        }

        @Test
        void bytesThatAreNotInTheDeclaredEncoding() {
            String xml = replace(valid(), NfeXml.SUPPLIER_NAME, "São João");

            assertThat(parser.parse(stream(xml, StandardCharsets.ISO_8859_1)))
                    .isEqualTo(new ParseResult.Rejected(List.of(new DocumentIssue("MALFORMED_XML", null, null,
                            "O arquivo não é um XML bem formado."))));
        }

        @ParameterizedTest
        @ValueSource(strings = {"<outra/>", "<nfeProc xmlns=\"urn:outro\"/>",
                "<procEventoNFe xmlns=\"http://www.portalfiscal.inf.br/nfe\"/>"})
        void anotherDocument(String xml) {
            assertOnly(xml, "UNEXPECTED_ROOT", null, null);
        }

        /** Escolher um dos dois valores permitiria mostrar uma nota e gravar outra. */
        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "<vNF>|<vNF>1.00</vNF><vNF>|NFe/infNFe/total/ICMSTot/vNF",
                "<ide>|<ide><serie>7</serie></ide><ide>|NFe/infNFe/ide/serie",
                "<cProd>P-1</cProd>|<cProd>P-1</cProd><cProd>P-9</cProd>|NFe/infNFe/det/prod/cProd",
                "<NFe |<NFe><infNFe Id=\"outro\"/></NFe><NFe |NFe/infNFe/@Id"})
        void theSameFieldTwice(String from, String to, String field) {
            assertOnly(replace(valid(), from, to), "REPEATED_FIELD", field, null);
        }

        @Test
        void moreItemsOrInstallmentsThanTheLayoutAllows() {
            assertOnly(new NfeXml().items("0.00", "<det/>".repeat(991)).xml(),
                    "TOO_MANY_ENTRIES", INF_NFE + "det", null);
            assertOnly(new NfeXml().installments("<dup/>".repeat(121)).xml(),
                    "TOO_MANY_ENTRIES", INF_NFE + "cobr/dup", null);
        }

        private String withDoctype(String doctype) {
            return replace(valid(), "?><nfeProc", "?>" + doctype + "<nfeProc");
        }
    }

    private static String valid() {
        return new NfeXml().xml();
    }

    private ParseResult.Invoice fixture(String name) {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/nfe/" + name)) {
            return assertInvoice(parser.parse(in));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private ParseResult.Invoice invoice(String xml) {
        return assertInvoice(parser.parse(stream(xml, StandardCharsets.UTF_8)));
    }

    private static ParseResult.Invoice assertInvoice(ParseResult result) {
        assertThat(result).isInstanceOf(ParseResult.Invoice.class);
        return (ParseResult.Invoice) result;
    }

    private List<DocumentIssue> issues(String xml) {
        ParseResult result = parser.parse(stream(xml, StandardCharsets.UTF_8));
        assertThat(result).isInstanceOf(ParseResult.Rejected.class);
        return ((ParseResult.Rejected) result).issues();
    }

    private void assertOnly(String xml, String code, String field, Integer lineNumber) {
        assertThat(issues(xml)).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(code);
            assertThat(issue.field()).isEqualTo(field);
            assertThat(issue.lineNumber()).isEqualTo(lineNumber);
            assertThat(issue.message()).isNotBlank().hasSizeLessThanOrEqualTo(300);
        });
    }

    private static InputStream stream(String xml, Charset charset) {
        return new ByteArrayInputStream(xml.getBytes(charset));
    }
}
