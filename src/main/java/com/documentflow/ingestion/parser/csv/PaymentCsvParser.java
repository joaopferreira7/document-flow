package com.documentflow.ingestion.parser.csv;

import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.records.PaymentContent;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.TaxId;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Pagamentos: uma linha por pagamento de uma nota. Quem quita várias notas de uma vez manda uma linha
 * para cada, com referências diferentes.
 */
@Component
public class PaymentCsvParser implements DocumentParser {

    private record Key(Cnpj company, String externalReference) {
    }

    @Override
    public DocumentType type() {
        return CsvTemplate.PAYMENTS.type();
    }

    @Override
    public String version() {
        return "csv-1";
    }

    @Override
    public ParseResult parse(InputStream content) {
        Issues issues = new Issues();
        List<ParseResult.CsvPayment> payments = new ArrayList<>();
        Set<Key> references = new HashSet<>();
        for (CsvRow row : CsvFile.read(content, CsvTemplate.PAYMENTS, issues)) {
            Cnpj company = row.required("company_cnpj", Cnpj::parse, CsvValues.CNPJ_EXPECTED);
            String reference = row.required("external_reference", CsvValues.text(60), "até 60 caracteres");
            TaxId supplier = row.required("supplier_cnpj", CsvValues::taxId, CsvValues.TAX_ID_EXPECTED);
            LocalDate date = row.required("payment_date", CsvValues::date, CsvValues.DATE_EXPECTED);
            BigDecimal amount = row.required("amount", CsvValues.positiveDecimal(13, 2),
                    "maior que zero, com vírgula decimal, sem separador de milhar e até 2 casas");
            AccessKey accessKey = row.optional("invoice_access_key", CsvValues::accessKey,
                    "a chave de acesso tem 44 posições e dígito verificador");
            Integer number = row.optional("invoice_number", CsvValues.integer(999_999_999),
                    "só os dígitos do número da nota");

            if (company != null && reference != null && !references.add(new Key(company, reference))) {
                row.issues().add("DUPLICATE_REFERENCE", "external_reference", row.line(),
                        "A referência se repete no arquivo; cada pagamento tem a sua.");
            } else if (company != null && reference != null && supplier != null && date != null && amount != null) {
                payments.add(new ParseResult.CsvPayment(company, supplier,
                        new PaymentContent(reference, date, amount, accessKey, number), row.line()));
            }
        }
        return issues.isEmpty() ? new ParseResult.Payments(payments) : issues.rejected();
    }
}
