package com.neighbortrade.module.dispute.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.dispute.service.*;
import com.neighbortrade.common.api.JsonProjection;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import java.time.*;
import java.util.*;

@RestController @RequestMapping("/api") @PreAuthorize("hasAnyRole('USER','ADMIN')")
public class GovernanceController {
    private final GovernanceQueryService queries;
    private final GovernanceCaseService cases; private final EvidenceService evidence; private final GovernanceWindowService windows;
    private final AppealService appeals; private final PunishmentService punishments; private final AssociationService associations;
    public GovernanceController(GovernanceCaseService cases,EvidenceService evidence,GovernanceWindowService windows,AppealService appeals,PunishmentService punishments,AssociationService associations,GovernanceQueryService queries) {
        this.queries=queries;
        this.cases=cases;this.evidence=evidence;this.windows=windows;this.appeals=appeals;this.punishments=punishments;this.associations=associations;
    }
    private static ApiResponse<Object> response(Object value) { return ApiResponse.success(JsonProjection.view(value)); }
    private static LocalDateTime utc(Instant value) { return value==null?null:LocalDateTime.ofInstant(value,ZoneOffset.UTC); }
    @GetMapping("/cases") public ApiResponse<Object> cases(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return response(queries.page("cases",a,page,size)); }
    @GetMapping("/cases/{id}") public ApiResponse<Object> detail(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(cases.detail(a,id)); }
    @PostMapping("/cases") public ApiResponse<Long> open(@AuthenticationPrincipal AuthenticatedUser a,@Valid @RequestBody OpenCase r) { return ApiResponse.success(cases.open(a,r.reservationId(),r.title(),r.reason())); }
    @PostMapping("/cases/{id}/statements") public ApiResponse<Long> statement(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Statement r) { return ApiResponse.success(cases.statement(a,id,r.content())); }
    @PostMapping("/cases/{id}/evidences") public ApiResponse<Long> upload(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@RequestParam String description,@RequestPart MultipartFile file) { return ApiResponse.success(evidence.upload(a,id,description,file)); }
    @PostMapping("/cases/{id}/review-evidences") public ApiResponse<Long> reviewUpload(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@RequestParam String description,@RequestParam Instant discoveredAt,@RequestPart MultipartFile file) { return ApiResponse.success(evidence.uploadReview(a,id,description,utc(discoveredAt),file)); }
    @GetMapping("/evidences/{id}/content") public ResponseEntity<byte[]> download(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) {
        var content=evidence.download(a,id);return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.mimeType())).cacheControl(CacheControl.noStore().cachePrivate())
            .header("Content-Disposition","attachment; filename=\"evidence-"+id+"\"").header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","sandbox").body(content.bytes());
    }
    @PostMapping("/admin/evidences/{id}/review") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> evidenceReview(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody EvidenceReview r) { evidence.review(a,id,r.status(),r.reason(),r.assignmentVersion());return ApiResponse.success(null); }
    @PostMapping("/admin/cases/{id}/contacts") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> contact(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Contact r) { return ApiResponse.success(cases.contact(a,id,r.partyUserId(),r.method(),r.outcome(),r.note(),utc(r.contactedAt()),r.assignmentVersion())); }
    @PostMapping("/admin/cases/{id}/reservation-resolution") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> resolve(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Resolution r) { return ApiResponse.success(cases.resolveReservation(a,id,r.outcome(),r.reason(),r.assignmentVersion())); }
    @PostMapping("/admin/cases/{id}/decisions") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> decide(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Decision r) { return ApiResponse.success(cases.decide(a,id,r.subjectUserId(),r.result(),r.explanation(),r.basis(),r.assignmentVersion())); }
    @PostMapping("/admin/governance-windows/{id}/extend") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> extend(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Extension r) { windows.extend(a,id,r.amount(),r.reason(),r.assignmentVersion());return ApiResponse.success(null); }
    @GetMapping("/admin/cases/{id}/assignees") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Object> assignees(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(cases.assignees(a,id)); }
    @PostMapping("/admin/cases/{id}/assignment") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Integer> assign(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Assignment r) { return ApiResponse.success(cases.assign(a,id,r.assignmentVersion(),r.assigneeId(),r.reason())); }
    @PostMapping("/admin/cases/{id}/handover-reviews") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> reviewHandover(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody HandoverReview r) { return ApiResponse.success(cases.reviewHandover(a,id,r.reportId(),r.assignmentVersion(),r.outcome(),r.reason())); }
    @GetMapping("/appeals") public ApiResponse<Object> appeals(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return response(queries.page("appeals",a,page,size)); }
    @GetMapping("/appeals/{id}") public ApiResponse<Object> appeal(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(appeals.detail(a,id)); }
    @PostMapping("/decisions/{id}/appeals") public ApiResponse<Long> appeal(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Reason r) { return ApiResponse.success(appeals.submit(a,id,r.reason())); }
    @PostMapping("/admin/appeals/{id}/review") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> review(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Review r) { return ApiResponse.success(appeals.review(a,id,r.outcome(),r.result(),r.reason(),r.basis())); }
    @PostMapping("/appeals/{id}/reexaminations") public ApiResponse<Long> reexam(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody NewEvidence r) { return ApiResponse.success(appeals.requestReexam(a,id,r.reason(),r.summary(),utc(r.discoveredAt()),r.discoveryExplanation(),r.evidenceIds())); }
    @GetMapping("/reexaminations/{id}/kind") public ApiResponse<String> reviewKind(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return ApiResponse.success(cases.reviewKind(a,id)); }
    @GetMapping("/reexaminations/{id}") public ApiResponse<Object> reexam(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(appeals.reexamDetail(a,id)); }
    @PostMapping("/admin/reexaminations/{id}/accept") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> acceptReview(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Approval r) { appeals.acceptReexam(a,id,r.approve(),r.reason());return ApiResponse.success(null); }
    @PostMapping("/reexaminations/{id}/replies") public ApiResponse<Long> reply(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Statement r) { return ApiResponse.success(appeals.reply(a,id,r.content())); }
    @PostMapping("/admin/reexaminations/{id}/review") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> conclude(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Review r) { return ApiResponse.success(appeals.resolveReexam(a,id,r.outcome(),r.result(),r.reason(),r.basis())); }
    @GetMapping("/punishments") public ApiResponse<Object> punishments(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return response(queries.page("punishments",a,page,size)); }
    @GetMapping("/punishments/{id}") public ApiResponse<Object> punishment(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(punishments.detail(a,id)); }
    @PostMapping("/admin/punishments") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> propose(@AuthenticationPrincipal AuthenticatedUser a,@Valid @RequestBody Punishment r) { return ApiResponse.success(punishments.propose(a,r.userId(),r.decisionId(),r.punishmentType(),r.scope(),r.reason(),utc(r.startAt()),utc(r.endAt()))); }
    @PostMapping("/admin/punishments/{id}/approval") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> approve(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Approval r) { punishments.approve(a,id,r.approve(),r.reason());return ApiResponse.success(null); }
    @PostMapping("/admin/punishments/{id}/pause-requests") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> pause(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Pause r) { return ApiResponse.success(punishments.requestPause(a,id,r.scope(),r.reason())); }
    @PostMapping("/admin/punishment-pauses/{id}/review") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> pauseReview(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody PauseApproval r) { punishments.reviewPause(a,id,r.approve(),r.reason(),r.hours());return ApiResponse.success(null); }
    @GetMapping("/association-cases") public ApiResponse<Object> associations(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return response(queries.page("association-cases",a,page,size)); }
    @GetMapping("/association-cases/{id}") public ApiResponse<Object> association(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(associations.detail(a,id)); }
    @PostMapping("/admin/association-cases") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Long> associate(@AuthenticationPrincipal AuthenticatedUser a,@Valid @RequestBody Association r) { return ApiResponse.success(associations.open(a,r.primaryUserId(),r.suspectedUserId(),r.signal(),r.reason(),r.evidenceSummary())); }
    @PostMapping("/association-cases/{id}/statements") public ApiResponse<Long> associationStatement(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Statement r) { return ApiResponse.success(evidence.associationStatement(a,id,r.content())); }
    @PostMapping("/association-cases/{id}/evidences") public ApiResponse<Long> associationEvidence(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@RequestParam String description,@RequestParam(required=false) Instant discoveredAt,@RequestPart MultipartFile file) { return ApiResponse.success(evidence.uploadAssociation(a,id,description,utc(discoveredAt),file)); }
    @PostMapping("/admin/association-cases/{id}/extend") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> associationExtend(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Extension r) { associations.extend(a,id,r.amount(),r.reason());return ApiResponse.success(null); }
    @PostMapping("/admin/association-cases/{id}/decision") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> associationDecision(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Approval r) { associations.decide(a,id,r.approve(),r.reason());return ApiResponse.success(null); }
    @PostMapping("/association-cases/{id}/appeals") public ApiResponse<Long> associationAppeal(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Reason r) { return ApiResponse.success(associations.appeal(a,id,r.reason())); }
    @GetMapping("/association-appeals/{id}") public ApiResponse<Object> associationAppealDetail(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(associations.appealDetail(a,id)); }
    @PostMapping("/admin/association-appeals/{id}/review") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> associationAppealReview(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody AssociationReview r) { associations.reviewAppeal(a,id,r.outcome(),r.reason()+"\n\n判断依据："+r.basis());return ApiResponse.success(null); }
    @PostMapping("/association-appeals/{id}/reexaminations") public ApiResponse<Long> associationReexam(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody NewEvidence r) { return ApiResponse.success(associations.requestReexam(a,id,r.reason(),r.summary(),utc(r.discoveredAt()),r.discoveryExplanation(),r.evidenceIds())); }
    @GetMapping("/association-reexaminations/{id}") public ApiResponse<Object> associationReexam(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(associations.reexamDetail(a,id)); }
    @PostMapping("/admin/association-reexaminations/{id}/accept") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> associationReexamAccept(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Approval r) { associations.acceptReexam(a,id,r.approve(),r.reason());return ApiResponse.success(null); }
    @PostMapping("/association-reexaminations/{id}/replies") public ApiResponse<Long> associationReexamReply(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Reply r) { return ApiResponse.success(evidence.associationReviewReply(a,id,r.phase(),r.content())); }
    @PostMapping("/admin/association-reexaminations/{id}/review") @PreAuthorize("hasRole('ADMIN')") public ApiResponse<Void> associationReexamReview(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody AssociationReview r) { associations.resolveReexam(a,id,r.outcome(),r.reason()+"\n\n判断依据："+r.basis());return ApiResponse.success(null); }
    public record OpenCase(@NotNull @Positive Long reservationId,@NotBlank @Size(max=200) String title,@NotBlank @Size(max=10000) String reason) { }
    public record Statement(@NotBlank @Size(max=10000) String content) { }
    public record Reason(@NotBlank @Size(max=10000) String reason) { }
    public record Contact(@NotNull @Positive Long partyUserId,@NotBlank String method,@NotBlank String outcome,@NotBlank @Size(max=2000) String note,@NotNull Instant contactedAt,@Min(0) Integer assignmentVersion) { }
    public record AssociationReview(@NotBlank String outcome,@NotBlank @Size(max=4000) String reason,@NotBlank @Size(max=4000) String basis) { }
    public record Resolution(@NotBlank String outcome,@NotBlank @Size(max=10000) String reason,@Min(0) Integer assignmentVersion) { }
    public record Decision(@NotNull @Positive Long subjectUserId,@NotBlank String result,@NotBlank @Size(max=10000) String explanation,@NotBlank @Size(max=10000) String basis,@Min(0) Integer assignmentVersion) { }
    public record EvidenceReview(@NotBlank String status,@NotBlank @Size(max=800) String reason,@Min(0) Integer assignmentVersion) { }
    public record Extension(@Min(1) @Max(48) int amount,@NotBlank @Size(max=2000) String reason,@Min(0) Integer assignmentVersion) { }
    public record Assignment(@NotNull @Min(0) Integer assignmentVersion,@Positive Long assigneeId,@NotBlank @Size(max=600) String reason) { }
    public record HandoverReview(@NotNull @Positive Long reportId,@Min(0) Integer assignmentVersion,@NotBlank String outcome,@NotBlank @Size(max=1000) String reason) { }
    public record Review(@NotBlank String outcome,String result,@NotBlank @Size(max=10000) String reason,@NotBlank @Size(max=10000) String basis) { }
    public record NewEvidence(@NotBlank @Size(max=10000) String reason,@NotBlank @Size(max=10000) String summary,@NotNull Instant discoveredAt,@NotBlank @Size(max=2000) String discoveryExplanation,@NotEmpty @Size(max=20) List<@NotNull @Positive Long> evidenceIds) { }
    public record Approval(@NotNull Boolean approve,@NotBlank @Size(max=1000) String reason) { }
    public record Punishment(@NotNull @Positive Long userId,@NotNull @Positive Long decisionId,@NotBlank String punishmentType,@NotBlank String scope,@NotBlank @Size(max=1000) String reason,@NotNull Instant startAt,Instant endAt) { }
    public record Pause(@NotBlank String scope,@NotBlank @Size(max=10000) String reason) { }
    public record PauseApproval(@NotNull Boolean approve,@NotBlank @Size(max=1000) String reason,@Min(0) @Max(48) int hours) { }
    public record Association(@NotNull @Positive Long primaryUserId,@NotNull @Positive Long suspectedUserId,@NotBlank String signal,@NotBlank @Size(max=9000) String reason,@NotBlank @Size(max=10000) String evidenceSummary) { }
    public record Reply(@NotBlank String phase,@NotBlank @Size(max=10000) String content) { }
}
