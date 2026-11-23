package com.neighbortrade.module.user.repository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
@Repository
public class CreditProjectionRepository {
    private final JdbcTemplate jdbc;
    public CreditProjectionRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public com.neighbortrade.module.user.dto.CreditSummaryResponse counts(long user) {
        var row=jdbc.queryForMap("SELECT COUNT(*) AS current_decisions,COALESCE(SUM(d.responsibility_result='VIOLATION'),0) AS current_violations,COALESCE(SUM(d.responsibility_result='INSUFFICIENT_EVIDENCE'),0) AS insufficient_evidence FROM case_decisions d WHERE d.subject_user_id=? AND d.is_final=1 AND NOT EXISTS(SELECT 1 FROM case_decisions newer WHERE newer.dispute_case_id=d.dispute_case_id AND newer.subject_user_id=d.subject_user_id AND newer.is_final=1 AND newer.decision_round>d.decision_round)",user);
        long history=jdbc.queryForObject("SELECT COUNT(*) FROM case_decisions WHERE subject_user_id=? AND is_final=1",Long.class,user);
        long penalties=jdbc.queryForObject("SELECT COUNT(*) FROM punishments WHERE user_id=? AND status='ACTIVE' AND start_at<=UTC_TIMESTAMP(3) AND (is_permanent=1 OR end_at>UTC_TIMESTAMP(3))",Long.class,user);
        return new com.neighbortrade.module.user.dto.CreditSummaryResponse(((Number)row.get("current_decisions")).longValue(),((Number)row.get("current_violations")).longValue(),((Number)row.get("insufficient_evidence")).longValue(),history,penalties);
    }
}
