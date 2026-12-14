package com.documentflow.iam.web;

import com.documentflow.iam.application.MemberService;
import com.documentflow.iam.domain.AccountStatus;
import com.documentflow.iam.domain.Role;
import com.documentflow.iam.persistence.MemberView;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members")
class MemberController {

    private final MemberService members;

    MemberController(MemberService members) {
        this.members = members;
    }

    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<MemberView> list(@PageableDefault(size = 20) Pageable pageable) {
        return members.list(pageable);
    }

    @PatchMapping("/{id}")
    @PreAuthorize(Authz.MANAGER)
    MemberView update(@PathVariable UUID id, @RequestBody UpdateMemberRequest r) {
        return members.update(id, r.role(), r.status());
    }

    record UpdateMemberRequest(Role role, AccountStatus status) {
    }
}
