package com.capitalone.payrecon.casemgmt.ai;

import com.capitalone.payrecon.casemgmt.domain.CaseEntity;
import com.capitalone.payrecon.casemgmt.repository.CaseRepository;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Natural-Language Query Agent for operational analysts.
 * Translates analyst questions into safe parameterized query executions.
 * Avoids raw text-to-SQL generation by constraining intent to verified query templates.
 */
@Service
public class AnalystQueryService {

    private final ChatClient chatClient;
    private final CaseRepository caseRepository;

    public record QueryIntent(String templateName, String merchantId, String status) {}

    public AnalystQueryService(ChatModel chatModel, CaseRepository caseRepository) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.caseRepository = caseRepository;
    }

    public List<CaseEntity> executeAnalystQuery(String naturalLanguageQuestion) {
        String systemPrompt = """
            You are a query intent extractor. Classify the user question into one of the following templates:
            1. FIND_BY_MERCHANT: extract merchantId
            2. FIND_BY_STATUS: extract status (FLAGGED, UNDER_REVIEW, RESOLVED)
            3. FIND_ALL: general search
            Respond with: TEMPLATE_NAME|MERCHANT_ID|STATUS
            """;

        String classification = chatClient.prompt()
            .system(systemPrompt)
            .user(naturalLanguageQuestion)
            .call()
            .content();

        if (classification != null && classification.contains("|")) {
            String[] parts = classification.trim().split("\\|");
            String template = parts[0];
            if ("FIND_BY_MERCHANT".equalsIgnoreCase(template) && parts.length > 1) {
                return caseRepository.findByMerchantId(parts[1].trim());
            } else if ("FIND_BY_STATUS".equalsIgnoreCase(template) && parts.length > 2) {
                try {
                    return caseRepository.findByStatus(CaseEntity.CaseStatus.valueOf(parts[2].trim().toUpperCase()));
                } catch (IllegalArgumentException ignored) {}
            }
        }

        return caseRepository.findAll();
    }
}
