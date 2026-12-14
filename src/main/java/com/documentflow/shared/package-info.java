/**
 * Código comum a todos os módulos: correlação de logs, formato de erro, segurança e configuração.
 * É um módulo aberto: os demais podem usar seus subpacotes.
 */
@ApplicationModule(type = ApplicationModule.Type.OPEN)
package com.documentflow.shared;

import org.springframework.modulith.ApplicationModule;
