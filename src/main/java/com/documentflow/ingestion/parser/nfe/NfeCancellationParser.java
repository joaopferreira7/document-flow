package com.documentflow.ingestion.parser.nfe;

import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.shared.taxid.AccessKey;
import java.io.InputStream;
import java.time.OffsetDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cancelamento de NF-e registrado na SEFAZ ({@code procEventoNFe}). Os outros eventos, como a carta de
 * correção, têm a mesma raiz e são recusados.
 */
@Component
class NfeCancellationParser implements DocumentParser {

    private static final XmlShape EVENT = new XmlShape();

    private static final XmlField TYPE = EVENT.field("evento/infEvento/tpEvento", "tipo do evento");
    private static final XmlField ENVIRONMENT = EVENT.field("evento/infEvento/tpAmb", "ambiente");
    private static final XmlField KEY = EVENT.field("evento/infEvento/chNFe", "chave de acesso");
    private static final XmlField STATUS = EVENT.field("retEvento/infEvento/cStat", "situação do registro");
    private static final XmlField REGISTERED_KEY =
            EVENT.field("retEvento/infEvento/chNFe", "chave de acesso no registro");
    private static final XmlField REGISTERED_AT = EVENT.field("retEvento/infEvento/dhRegEvento", "data do registro");
    private static final XmlField PROTOCOL = EVENT.field("retEvento/infEvento/nProt", "protocolo do registro");

    private final boolean acceptTestEnvironment;

    NfeCancellationParser(
            @Value("${documentflow.ingestion.accept-test-environment:false}") boolean acceptTestEnvironment) {
        this.acceptTestEnvironment = acceptTestEnvironment;
    }

    @Override
    public DocumentType type() {
        return DocumentType.NFE_CANCELLATION;
    }

    @Override
    public String version() {
        return "nfe-cancel-1";
    }

    @Override
    public ParseResult parse(InputStream content) {
        XmlGroup event;
        try {
            event = XmlReader.read(content, "procEventoNFe", EVENT);
        } catch (UnreadableXml e) {
            return e.rejected();
        }
        Issues issues = new Issues();
        Fields f = new Fields(event, issues);
        checkScope(f, issues);
        if (!issues.isEmpty()) {
            return issues.rejected();
        }

        AccessKey key = f.required(KEY, AccessKey::new);
        OffsetDateTime registeredAt = f.required(REGISTERED_AT, Values::dateTime);
        String protocol = f.required(PROTOCOL, Values.PROTOCOL);
        f.mustExist(TYPE, ENVIRONMENT, STATUS);
        if (!issues.isEmpty()) {
            return issues.rejected();
        }

        if (!key.model().equals(AccessKey.MODEL_NFE)) {
            issues.add("UNSUPPORTED_MODEL", KEY.path(), null,
                    "O cancelamento não é de uma NF-e (modelo 55).");
        }
        if (f.differs(REGISTERED_KEY, key.value())) {
            issues.add("PROTOCOL_MISMATCH", REGISTERED_KEY.path(), null,
                    "O registro na SEFAZ é do cancelamento de outra nota.");
        }
        if (!issues.isEmpty()) {
            return issues.rejected();
        }
        return new ParseResult.Cancellation(key, registeredAt.toInstant(), protocol);
    }

    private void checkScope(Fields f, Issues issues) {
        if (f.differs(TYPE, "110111")) {
            issues.add("UNSUPPORTED_EVENT", TYPE.path(), null,
                    "O evento não é um cancelamento de NF-e. Carta de correção e outros eventos não são aceitos.");
        } else if (f.differs(ENVIRONMENT, "1") && !acceptTestEnvironment) {
            issues.add("TEST_ENVIRONMENT", ENVIRONMENT.path(), null,
                    "O cancelamento é do ambiente de homologação e não tem valor fiscal.");
        } else if (f.differs(STATUS, "135", "136", "155")) {
            // 135: vinculado à nota; 136: registrado sem vínculo; 155: homologado fora do prazo
            issues.add("EVENT_NOT_REGISTERED", STATUS.path(), null, "O cancelamento não foi registrado pela SEFAZ.");
        }
    }
}
