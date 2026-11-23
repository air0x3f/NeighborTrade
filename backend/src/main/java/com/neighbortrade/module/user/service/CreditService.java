package com.neighbortrade.module.user.service;
import com.neighbortrade.module.user.repository.CreditProjectionRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class CreditService {
    private final CreditProjectionRepository repository;
    public CreditService(CreditProjectionRepository repository) { this.repository=repository; }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public com.neighbortrade.module.user.dto.CreditSummaryResponse mine(AuthenticatedUser actor) { return repository.counts(actor.id()); }
}
