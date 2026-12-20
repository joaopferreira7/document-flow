package com.documentflow.reconciliation.web;

import com.documentflow.reconciliation.application.RunService;
import com.documentflow.reconciliation.application.RunView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Conferência sob demanda: o pedido é aceito e executa em segundo plano. */
@RestController
@RequestMapping("/api/v1/reconciliation-runs")
class RunController {

    private final RunService runs;

    RunController(RunService runs) {
        this.runs = runs;
    }

    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<RunView> list(@PageableDefault(size = 20) Pageable pageable) {
        return runs.list(pageable);
    }

    @PostMapping
    @PreAuthorize(Authz.OPERATOR)
    @ResponseStatus(HttpStatus.ACCEPTED)
    RunView request() {
        return runs.request();
    }
}
