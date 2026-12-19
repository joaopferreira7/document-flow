package com.documentflow.processing;

/**
 * O trabalho de um tipo de job. Todos os métodos são chamados com a organização do job no contexto.
 * Só {@link #run} fica fora de transação; os demais são confirmados junto com o estado do job,
 * então o efeito deles acontece uma única vez.
 */
public interface JobHandler {

    JobType type();

    /** O worker assumiu o job. */
    void started(Job job);

    /**
     * Lê e calcula, sem gravar nada. O que devolver é aplicado na transação que conclui o job; se o
     * worker tiver perdido a posse até lá, é descartado.
     *
     * @throws PermanentJobFailure se repetir não adianta
     * @throws Exception           qualquer outra falha é tratada como passageira
     */
    Runnable run(Job job) throws Exception;

    /** Falhou e vai tentar de novo. */
    void retrying(Job job, String reason);

    /** Falha permanente: a mesma exceção que {@link #run} ou o efeito dele lançou. */
    void rejected(Job job, PermanentJobFailure failure);

    /** As tentativas acabaram. */
    void exhausted(Job job, String reason);
}
