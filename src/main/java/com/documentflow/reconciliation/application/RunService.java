package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.ReconciliationRun;
import com.documentflow.reconciliation.persistence.ReconciliationRunRepository;
import com.documentflow.shared.web.PageResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Conferência sob demanda e o registro das que houve. */
@Service
public class RunService {

    private final ConferenceRequests requests;
    private final ReconciliationRunRepository runs;

    RunService(ConferenceRequests requests, ReconciliationRunRepository runs) {
        this.requests = requests;
        this.runs = runs;
    }

    /** Se já há uma esperando, é ela que volta. */
    @Transactional
    public RunView request() {
        return RunView.of(requests.request(ReconciliationRun.Trigger.ON_DEMAND));
    }

    @Transactional(readOnly = true)
    public PageResponse<RunView> list(Pageable pageable) {
        return PageResponse.of(runs.findAllByOrderByRequestedAtDescIdDesc(
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())), RunView::of);
    }
}
