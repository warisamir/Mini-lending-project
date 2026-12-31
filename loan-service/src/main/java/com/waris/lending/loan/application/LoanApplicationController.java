package com.waris.lending.loan.application;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.waris.lending.loan.consent.ConsentAction;
import com.waris.lending.loan.consent.ConsentEvent;
import com.waris.lending.loan.consent.ConsentPurpose;
import com.waris.lending.platform.web.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/applications")
@RequiredArgsConstructor
class LoanApplicationController {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final LoanApplicationService service;

    record EditRequest(@NotNull Long version, @NotNull @Valid ApplicationDetails details) {
    }

    record ConsentRequest(@NotNull ConsentPurpose purpose, @NotNull ConsentAction action,
            @NotBlank @Size(max = 40) String noticeVersion) {
    }

    record ConsentView(ConsentPurpose purpose, ConsentAction action, String noticeVersion, Instant recordedAt) {

        static ConsentView of(ConsentEvent event) {
            return new ConsentView(event.getPurpose(), event.getAction(), event.getNoticeVersion(),
                    event.getRecordedAt());
        }

    }

    @PostMapping
    ResponseEntity<ApplicationView> create(@AuthenticationPrincipal Jwt token,
            @Valid @RequestBody ApplicationDetails details) {
        ApplicationView view = ApplicationView.of(service.create(Actor.from(token), details));
        return ResponseEntity.created(URI.create("/api/v1/applications/" + view.id())).body(view);
    }

    @GetMapping
    ApplicationView.ViewPage list(@AuthenticationPrincipal Jwt token,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApplicationView.ViewPage
                .of(service.list(Actor.from(token), PageRequest.of(page, size, NEWEST_FIRST)));
    }

    @GetMapping("/{id}")
    ApplicationView get(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return ApplicationView.of(service.get(Actor.from(token), id));
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void edit(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
            @Valid @RequestBody EditRequest request) {
        service.edit(Actor.from(token), id, request.version(), request.details());
    }

    @PostMapping("/{id}/submit")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void submit(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        service.submit(Actor.from(token), id);
    }

    @PostMapping("/{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        service.withdraw(Actor.from(token), id);
    }

    @PostMapping("/{id}/consents")
    @ResponseStatus(HttpStatus.CREATED)
    ConsentView recordConsent(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
            @Valid @RequestBody ConsentRequest request) {
        return ConsentView.of(service.recordConsent(Actor.from(token), id, request.purpose(), request.action(),
                request.noticeVersion()));
    }

    @GetMapping("/{id}/consents")
    List<ConsentView> consents(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return service.consentHistory(Actor.from(token), id).stream().map(ConsentView::of).toList();
    }

}
