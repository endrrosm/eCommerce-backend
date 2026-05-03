package com.ecommerce.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.backend.DTO.request.AiChatRequest;
import com.ecommerce.backend.DTO.response.AiChatResponse;
import com.ecommerce.backend.security.AuthenticatedUser;
import com.ecommerce.backend.service.AiAgentService;

@RestController
@RequestMapping("/api/ai")
@CrossOrigin(origins = "http://localhost:4200", allowCredentials = "true")
public class AiController {
    private final AiAgentService aiAgentService;

    public AiController(AiAgentService aiAgentService) {
        this.aiAgentService = aiAgentService;
    }

    @PostMapping("/chat")
    public ResponseEntity<AiChatResponse> chat(
        @RequestBody AiChatRequest request,
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return ResponseEntity.ok(aiAgentService.answer(request, authenticatedUser));
    }
}
