package com.documentflow.reconciliation.rules;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * O que uma regra encontrou.
 *
 * @param keys     as chaves de negócio envolvidas; com o código da regra, dizem se é a mesma divergência
 * @param expected o valor esperado, para quem trata a divergência
 * @param actual   o valor encontrado
 * @param details  o resto do que foi comparado. Muda a divergência tanto quanto os dois valores
 */
public record FindingCandidate(RuleCode rule, Severity severity, List<String> keys, UUID companyId, UUID invoiceId,
        UUID purchaseOrderId, UUID paymentId, UUID documentId, String expected, String actual,
        Map<String, String> details) {

    public FindingCandidate {
        keys = List.copyOf(keys);
        details = java.util.Collections.unmodifiableMap(new TreeMap<>(details));
    }

    /** A identidade da divergência: a regra e as chaves. Gravidade e valores ficam de fora. */
    public String fingerprint() {
        List<String> parts = new ArrayList<>();
        parts.add(rule.name());
        parts.addAll(keys);
        return hash(parts);
    }

    /** O que foi comparado. Se mudar, a divergência é reaberta (RF-036). */
    public String valuesHash() {
        List<String> parts = new ArrayList<>();
        parts.add(expected);
        parts.add(actual);
        details.forEach((key, value) -> {
            parts.add(key);
            parts.add(value);
        });
        return hash(parts);
    }

    private static String hash(List<String> parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : parts) {
                byte[] bytes = String.valueOf(part).getBytes(StandardCharsets.UTF_8);
                // o tamanho antes do texto: ["ab", "c"] e ["a", "bc"] não podem dar o mesmo resultado
                digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
