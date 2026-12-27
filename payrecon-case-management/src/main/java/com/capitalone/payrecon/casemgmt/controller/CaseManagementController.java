package com.capitalone.payrecon.casemgmt.controller;

import com.capitalone.payrecon.casemgmt.ai.AnalystQueryService;
import com.capitalone.payrecon.casemgmt.ai.SpringAiTriageAgent;
import com.capitalone.payrecon.casemgmt.domain.CaseEntity;
import com.capitalone.payrecon.casemgmt.repository.CaseRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * REST API backing the PayRecon React 18 Dashboard:
 * - Case review queue & SOX 404 four-eyes maker-checker transitions
 * - Natural-Language Query (NLQ) copilot endpoint
 */
@RestController
@RequestMapping("/api/v1/cases")
@CrossOrigin(origins = {"http://localhost:3000", "http://localhost:5173"})
public class CaseManagementController {

    private static final BigDecimal FOUR_EYES_THRESHOLD = new BigDecimal("50.00");

    private final CaseRepository caseRepository;
    private final AnalystQueryService analystQueryService;
    private final SpringAiTriageAgent triageAgent;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public CaseManagementController(
        CaseRepository caseRepository,
        AnalystQueryService analystQueryService,
        SpringAiTriageAgent triageAgent,
        KafkaTemplate<String, Object> kafkaTemplate
    ) {
        this.caseRepository = caseRepository;
        this.analystQueryService = analystQueryService;
        this.triageAgent = triageAgent;
        this.kafkaTemplate = kafkaTemplate;
    }

    public record NaturalLanguageQueryRequest(String question) {}
    public record AssignRequest(String analystId) {}
    public record ResolveRequest(String actorId, String resolutionNote) {}

    public record CaseDto(
        String caseId,
        String merchantId,
        String transactionReference,
        BigDecimal varianceAmount,
        String status,
        AiRecommendationDto aiRecommendation,
        String assignedAnalyst,
        Instant createdAt,
        Instant resolvedAt
    ) {}

    public record AiRecommendationDto(
        String caseId,
        String action,
        BigDecimal suggestedAdjustmentAmount,
        Double confidenceScore,
        String rationale,
        List<String> evidenceCitations,
        boolean requiresSupervisorApproval
    ) {}

    @GetMapping
    public List<CaseDto> listCases(@RequestParam(value = "status", required = false) String status) {
        List<CaseEntity> entities = (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status))
            ? caseRepository.findByStatus(CaseEntity.CaseStatus.valueOf(status.toUpperCase()))
            : caseRepository.findAll();
        return entities.stream().map(this::toDto).toList();
    }

    @GetMapping("/{caseId}")
    public ResponseEntity<CaseDto> getCase(@PathVariable("caseId") String caseId) {
        return caseRepository.findById(caseId)
            .map(c -> ResponseEntity.ok(toDto(c)))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/query")
    public Map<String, Object> queryCases(@RequestBody NaturalLanguageQueryRequest request) {
        List<CaseDto> results = analystQueryService.executeAnalystQuery(request.question())
            .stream()
            .map(this::toDto)
            .toList();
        return Map.of(
            "question", request.question(),
            "count", results.size(),
            "results", results
        );
    }

    @PostMapping("/{caseId}/assign")
    public ResponseEntity<CaseDto> assignAnalyst(
        @PathVariable("caseId") String caseId,
        @RequestBody AssignRequest request
    ) {
        return caseRepository.findById(caseId)
            .map(c -> {
                c.assignToAnalyst(request.analystId());
                return ResponseEntity.ok(toDto(caseRepository.save(c)));
            })
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{caseId}/resolve")
    public ResponseEntity<CaseDto> resolveCase(
        @PathVariable("caseId") String caseId,
        @RequestBody ResolveRequest request
    ) {
        return caseRepository.findById(caseId)
            .map(c -> {
                if (c.getVarianceAmount().abs().compareTo(FOUR_EYES_THRESHOLD) > 0
                    && c.getStatus() != CaseEntity.CaseStatus.PENDING_SUPERVISOR_APPROVAL) {
                    c.requestSupervisorApproval(request.actorId());
                    return ResponseEntity.ok(toDto(caseRepository.save(c)));
                }
                c.approveResolution(request.actorId());
                CaseEntity saved = caseRepository.save(c);
                kafkaTemplate.send("cases.resolved", saved.getMerchantId(), toDto(saved));
                triageAgent.indexResolvedCase(saved,
                    request.resolutionNote() != null ? request.resolutionNote() : saved.getAiRationale());
                return ResponseEntity.ok(toDto(saved));
            })
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{caseId}/approve")
    public ResponseEntity<CaseDto> supervisorApprove(
        @PathVariable("caseId") String caseId,
        @RequestBody ResolveRequest request
    ) {
        return caseRepository.findById(caseId)
            .map(c -> {
                if (c.getStatus() != CaseEntity.CaseStatus.PENDING_SUPERVISOR_APPROVAL) {
                    return ResponseEntity.badRequest().<CaseDto>build();
                }
                c.approveResolution(request.actorId());
                CaseEntity saved = caseRepository.save(c);
                kafkaTemplate.send("cases.resolved", saved.getMerchantId(), toDto(saved));
                triageAgent.indexResolvedCase(saved,
                    request.resolutionNote() != null ? request.resolutionNote() : saved.getAiRationale());
                return ResponseEntity.ok(toDto(saved));
            })
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private CaseDto toDto(CaseEntity c) {
        AiRecommendationDto aiDto = c.getRecommendedAction() == null ? null : new AiRecommendationDto(
            c.getCaseId(),
            c.getRecommendedAction(),
            c.getVarianceAmount(),
            c.getAiConfidenceScore(),
            c.getAiRationale(),
            c.getEvidenceCitations(),
            c.isRequiresSupervisorApproval()
        );
        return new CaseDto(
            c.getCaseId(),
            c.getMerchantId(),
            c.getTransactionReference(),
            c.getVarianceAmount(),
            c.getStatus().name(),
            aiDto,
            c.getAssignedAnalyst(),
            c.getCreatedAt(),
            c.getResolvedAt()
        );
    }
}
