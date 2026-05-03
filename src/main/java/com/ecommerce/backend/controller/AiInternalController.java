package com.ecommerce.backend.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.backend.DTO.request.AiSqlExecutionRequest;
import com.ecommerce.backend.DTO.response.AiSqlExecutionResponse;
import com.ecommerce.backend.service.AiSqlExecutionService;

@RestController
@RequestMapping("/api/internal/ai")
public class AiInternalController {
    private final AiSqlExecutionService aiSqlExecutionService;
    private final String internalApiKey;

    public AiInternalController(
        AiSqlExecutionService aiSqlExecutionService,
        @Value("${ai.internal-api-key:local-ai-internal-key}") String internalApiKey
    ) {
        this.aiSqlExecutionService = aiSqlExecutionService;
        this.internalApiKey = internalApiKey;
    }

    @PostMapping("/query-execution")
    public ResponseEntity<AiSqlExecutionResponse> execute(
        @RequestBody AiSqlExecutionRequest request,
        @RequestHeader(name = "X-AI-Internal-Key", required = false) String providedKey
    ) {
        if (providedKey == null || !providedKey.equals(internalApiKey)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new AiSqlExecutionResponse(false, null, null, 0, "invalid_internal_api_key"));
        }
        return ResponseEntity.ok(aiSqlExecutionService.execute(request));
    }
}
