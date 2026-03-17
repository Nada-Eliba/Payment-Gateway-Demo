package com.example.paymentgatewayservice.service;

import com.example.paymentgatewayservice.model.PaymentMethod;
import com.example.paymentgatewayservice.model.PaymentStatus;
import com.example.paymentgatewayservice.model.PaymentTransaction;
import com.example.paymentgatewayservice.repository.PaymentTransactionRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Service
public class PaymentService {

    private final PaymentTransactionRepository repository;
    private ScheduledExecutorService scheduler;

    public PaymentService(PaymentTransactionRepository repository) {
        this.repository = repository;
    }

    @PostConstruct
    public void init() {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r);
            t.setName("payment-completer");
            t.setDaemon(true);
            return t;
        });
    }

    @Transactional
    public PaymentTransaction initiate(UUID dealerId, BigDecimal amount, PaymentMethod method, String tenantId, String idempotencyKey) {
        // check idempotency first
        Optional<PaymentTransaction> existing = repository.findByRequestIdAndTenantId(idempotencyKey, tenantId);
        if (existing.isPresent()) return existing.get();

        PaymentTransaction tx = PaymentTransaction.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .dealerId(dealerId)
                .amount(amount)
                .method(method)
                .status(PaymentStatus.PENDING)
                .requestId(idempotencyKey)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

    PaymentTransaction saved = repository.save(tx);

    // schedule completion in ~5 seconds
    scheduler.schedule(() -> complete(saved.getId()), 5, TimeUnit.SECONDS);

    return saved;
    }

    @Transactional
    public void complete(UUID id) {
        repository.findById(id).ifPresent(tx -> {
            if (tx.getStatus() == PaymentStatus.PENDING) {
                tx.setStatus(PaymentStatus.SUCCESS);
                tx.setUpdatedAt(Instant.now());
                repository.save(tx);
            }
        });
    }

    @Transactional(readOnly = true)
    public Optional<PaymentTransaction> findById(UUID id) {
        return repository.findById(id);
    }
}
