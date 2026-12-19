package com.documentflow.ingestion.parser.nfe;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * O que ler de um XML. Tudo que não foi declarado aqui é pulado sem ocupar memória, e é por isso que
 * um campo novo no leiaute da NF-e não quebra a leitura.
 */
final class XmlShape {

    private final String path;
    private final int max;
    private final Set<String> fields = new HashSet<>();
    private final Map<String, XmlShape> groups = new HashMap<>();
    /** Elementos no caminho até um campo ou grupo. */
    private final Set<String> ancestors = new HashSet<>();

    XmlShape() {
        this("", 1);
    }

    private XmlShape(String path, int max) {
        this.path = path;
        this.max = max;
    }

    /** Declara um campo, que pode aparecer uma vez só. */
    XmlField field(String path, String label) {
        fields.add(path);
        addAncestors(path);
        return new XmlField(path, label);
    }

    /** Declara um grupo que se repete. Os campos dele são declarados no que este método devolve. */
    XmlShape repeated(String path, int max) {
        XmlShape group = new XmlShape(path, max);
        groups.put(path, group);
        addAncestors(path);
        return group;
    }

    private void addAncestors(String path) {
        for (int slash = path.lastIndexOf('/'); slash > 0; slash = path.lastIndexOf('/', slash - 1)) {
            ancestors.add(path.substring(0, slash));
        }
    }

    /** Onde o grupo fica no documento; vazio para o documento inteiro. */
    String path() {
        return path;
    }

    /** Quantas vezes o leiaute permite o grupo. */
    int max() {
        return max;
    }

    boolean isField(String path) {
        return fields.contains(path);
    }

    boolean leadsSomewhere(String path) {
        return fields.contains(path) || ancestors.contains(path);
    }

    /** O grupo que se repete neste caminho, ou {@code null}. */
    XmlShape group(String path) {
        return groups.get(path);
    }
}
