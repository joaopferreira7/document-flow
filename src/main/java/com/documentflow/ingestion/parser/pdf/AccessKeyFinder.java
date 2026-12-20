package com.documentflow.ingestion.parser.pdf;

import com.documentflow.shared.taxid.AccessKey;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Acha chaves de acesso num texto solto. Um candidato são 44 caracteres cercados por algo que não é
 * letra nem número, corridos ou nos 11 grupos de 4 em que o DANFE os imprime. O dígito verificador
 * sozinho deixaria passar uma sequência qualquer a cada dez; por isso também se exige mês válido.
 */
final class AccessKeyFinder {

    private static final String BEFORE = "(?<![0-9A-Z])";
    private static final String AFTER = "(?![0-9A-Z])";
    /** Espaço comum ou não separável; alguns geradores deixam mais de um. */
    private static final String SPACE = "[ \\u00A0]{1,3}";

    // dentro de um lookahead: os candidatos podem se sobrepor, e uma palavra de 4 letras antes da
    // chave não pode consumir os grupos dela
    private static final Pattern CANDIDATE = Pattern.compile(BEFORE + "(?=((?:[0-9A-Z]{4}" + SPACE
            + "){10}[0-9A-Z]{4}" + AFTER + "|[0-9A-Z]{44}" + AFTER + "))");

    private AccessKeyFinder() {
    }

    /** Sem repetições, na ordem em que aparecem. O modelo (55 ou 65) fica para quem chama. */
    static List<AccessKey> find(String text) {
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = CANDIDATE.matcher(text);
        while (matcher.find()) {
            String key = matcher.group(1).replaceAll("[ \\u00A0]", "");
            if (AccessKey.isValid(key) && validMonth(key)) {
                found.add(key);
            }
        }
        List<AccessKey> keys = new ArrayList<>();
        found.forEach(key -> keys.add(new AccessKey(key)));
        return keys;
    }

    private static boolean validMonth(String key) {
        int month = Integer.parseInt(key.substring(4, 6));
        return month >= 1 && month <= 12;
    }
}
