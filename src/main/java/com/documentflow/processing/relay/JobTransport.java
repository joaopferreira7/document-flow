package com.documentflow.processing.relay;

import java.util.UUID;

/** Como o worker fica sabendo que há um job. */
public interface JobTransport {

    /** @return {@code true} só quando o broker confirmou que guardou o aviso */
    boolean publish(UUID jobId);
}
