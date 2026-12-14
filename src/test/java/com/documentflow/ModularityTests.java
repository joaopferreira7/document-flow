package com.documentflow;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Falha o build se um módulo usar o interior de outro ou se surgir um ciclo entre módulos. */
class ModularityTests {

    @Test
    void modulesRespectTheirBoundaries() {
        ApplicationModules.of(DocumentFlowApplication.class).verify();
    }
}
