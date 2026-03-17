package com.example.paymentgatewayservice.controller;

import com.example.paymentgatewayservice.model.PaymentMethod;
import com.example.paymentgatewayservice.model.PaymentTransaction;
import com.example.paymentgatewayservice.service.PaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/payment")
@Validated
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    record InitiateRequest(@NotNull UUID dealerId, @NotNull @DecimalMin("0.01") BigDecimal amount, @NotNull PaymentMethod method) {}

    // Helper: extract tenant from Authorization header. For this demo we expect Authorization: Bearer tenant:<tenantId>
    private String tenantFromAuth(String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) return null;
        String token = authHeader.substring("Bearer ".length());
        if (token.startsWith("tenant:")) return token.substring("tenant:".length());
        return null;
    }

    @PostMapping("/initiate")
    public ResponseEntity<?> initiate(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantHeader,
                                      @RequestHeader(value = "Authorization", required = false) String authHeader,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                      @Valid @RequestBody InitiateRequest body) {

        if (tenantHeader == null || tenantHeader.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Missing X-Tenant-Id"));
        }

        String tokenTenant = tenantFromAuth(authHeader);
        if (tokenTenant == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid or missing Authorization token"));
        }

        if (!tokenTenant.equals(tenantHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Cross-tenant access is forbidden"));
        }

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Missing Idempotency-Key header"));
        }

        PaymentTransaction tx = paymentService.initiate(body.dealerId(), body.amount(), body.method(), tenantHeader, idempotencyKey);

        return ResponseEntity.status(HttpStatus.CREATED).body(tx);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> status(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantHeader,
                                    @RequestHeader(value = "Authorization", required = false) String authHeader,
                                    @PathVariable String id) {

        if (tenantHeader == null || tenantHeader.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Missing X-Tenant-Id"));
        }

        String tokenTenant = tenantFromAuth(authHeader);
        if (tokenTenant == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid or missing Authorization token"));
        }

        if (!tokenTenant.equals(tenantHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Cross-tenant access is forbidden"));
        }

        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid id"));
        }

        Optional<PaymentTransaction> opt = paymentService.findById(uuid);
        if (opt.isEmpty()) return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Not found"));

        PaymentTransaction tx = opt.get();
        if (!tx.getTenantId().equals(tenantHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Cross-tenant access is forbidden"));
        }

        return ResponseEntity.ok(tx);
    }
}
