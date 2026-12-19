package com.documentflow.ingestion.parser.nfe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Os campos lidos de um trecho do XML e, dentro dele, os grupos que se repetem. */
final class XmlGroup {

    private final Map<String, String> values = new HashMap<>();
    private final Map<String, List<XmlGroup>> groups = new HashMap<>();

    /** @return falso se o campo já tinha um valor */
    boolean put(String path, String value) {
        return values.putIfAbsent(path, value) == null;
    }

    XmlGroup newGroup(String path) {
        XmlGroup group = new XmlGroup();
        groups.computeIfAbsent(path, p -> new ArrayList<>()).add(group);
        return group;
    }

    /** O texto como está no arquivo, ou {@code null} se o campo não existe. */
    String raw(XmlField field) {
        return values.get(field.path());
    }

    /** Na ordem do arquivo. */
    List<XmlGroup> groups(String path) {
        return groups.getOrDefault(path, List.of());
    }
}
