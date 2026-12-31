package com.waris.lending.loan.agent;

import java.time.Instant;
import java.util.List;

import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Findings about the agents, for the person who owns them. */
@RestController
@RequestMapping("/api/v1/governance/reports")
@RequiredArgsConstructor
class GovernanceController {

    private final GovernanceCheck check;
    private final GovernanceStore store;

    record ReportView(long id, Instant periodStart, Instant periodEnd, int runs, int unreadAnswers,
            List<FindingView> findings) {

        static ReportView of(GovernanceReport report) {
            return new ReportView(report.id(), report.periodStart(), report.periodEnd(), report.runs(),
                    report.unreadAnswers(), report.findings().stream().map(finding -> new FindingView(finding.kind(),
                            finding.agent(), finding.detail(), finding.kind().recommendation())).toList());
        }

    }

    record FindingView(GovernanceReport.Kind kind, AgentId agent, String detail, String recommendation) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ReportView create(@AuthenticationPrincipal Jwt token) {
        Actor actor = Actor.from(token);
        actor.require(Role.AI_OWNER);
        return ReportView.of(check.run(actor.id()));
    }

    @GetMapping("/latest")
    ReportView latest(@AuthenticationPrincipal Jwt token) {
        Actor.from(token).require(Role.AI_OWNER);
        return store.latest().map(ReportView::of)
                .orElseThrow(() -> DomainException.notFound("There is no governance report yet"));
    }

}
