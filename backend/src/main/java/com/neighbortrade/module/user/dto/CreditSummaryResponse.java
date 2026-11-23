package com.neighbortrade.module.user.dto;
/** Private account projection; no case materials or other users' identities. */
public record CreditSummaryResponse(long currentDecisions,long currentViolations,long insufficientEvidence,long historicalDecisions,long activePunishments) { }
