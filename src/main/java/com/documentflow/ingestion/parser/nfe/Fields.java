package com.documentflow.ingestion.parser.nfe;

import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.Normalizer;
import java.util.Arrays;
import java.util.function.Function;

/**
 * Lê os campos de um grupo já convertidos e anota os que faltam ou têm valor inválido. Nesses casos
 * devolve {@code null}: só monte o resultado se {@link #complete()}.
 */
final class Fields {

    private final XmlGroup group;
    private final Issues issues;
    private final String path;
    private final String where;
    private final Integer lineNumber;
    private boolean complete = true;

    /** Campos que aparecem uma vez só no documento. */
    Fields(XmlGroup document, Issues issues) {
        this(document, issues, "", "", null);
    }

    /**
     * Campos de um grupo que se repete.
     *
     * @param path       caminho do grupo no documento
     * @param where      qual deles, para as mensagens: "item 3"
     * @param lineNumber número do item, ou {@code null} se o grupo não é um item
     */
    Fields(XmlGroup group, Issues issues, String path, String where, Integer lineNumber) {
        this.group = group;
        this.issues = issues;
        this.path = path;
        this.where = where;
        this.lineNumber = lineNumber;
    }

    /** @param convert lança {@link IllegalArgumentException} se o valor não serve */
    <T> T required(XmlField field, Function<String, ? extends T> convert) {
        String text = text(field);
        if (text == null) {
            add("MISSING_FIELD", field, "Falta o campo obrigatório ");
            return null;
        }
        return convert(field, text, convert);
    }

    /** Ausente é aceito; presente com valor inválido, não. */
    <T> T optional(XmlField field, Function<String, ? extends T> convert) {
        String text = text(field);
        return text == null ? null : convert(field, text, convert);
    }

    /** Para campos cujo valor já foi conferido: só anota os que faltam. */
    void mustExist(XmlField... fields) {
        for (XmlField field : fields) {
            required(field, Function.identity());
        }
    }

    /** Preenchido, e com um valor que não é nenhum dos esperados. Campo ausente não conta. */
    boolean differs(XmlField field, String... expected) {
        String text = text(field);
        return text != null && !Arrays.asList(expected).contains(text);
    }

    /** O elemento existe, mesmo vazio. */
    boolean has(XmlField field) {
        return group.raw(field) != null;
    }

    /** O texto sem espaços sobrando, ou {@code null} se o campo não existe ou está vazio. */
    String text(XmlField field) {
        return Normalizer.text(group.raw(field));
    }

    boolean complete() {
        return complete;
    }

    private <T> T convert(XmlField field, String text, Function<String, ? extends T> convert) {
        try {
            return convert.apply(text);
        } catch (IllegalArgumentException e) {
            add("INVALID_FIELD", field, "Valor inválido no campo ");
            return null;
        }
    }

    /** Sem o valor lido na mensagem: ele pode ser um dado pessoal. */
    private void add(String code, XmlField field, String text) {
        complete = false;
        issues.add(code, path.isEmpty() ? field.path() : path + "/" + field.path(), lineNumber,
                text + field.label() + " (" + field.tag() + (where.isEmpty() ? "" : ", " + where) + ").");
    }
}
