package com.documentflow.document;

/**
 * Um motivo pelo qual o conteúdo do documento não serve. A mensagem é mostrada ao usuário e não pode
 * trazer dado pessoal, como o CPF de um produtor rural.
 *
 * @param code       identificador estável, em inglês, para quem consome a API
 * @param field      caminho do campo no XML ou nome da coluna no CSV; nulo quando não é de um campo
 * @param lineNumber posição do item na nota ou número da linha do CSV; nulo quando não é de uma linha
 */
public record DocumentIssue(String code, String field, Integer lineNumber, String message) {
}
