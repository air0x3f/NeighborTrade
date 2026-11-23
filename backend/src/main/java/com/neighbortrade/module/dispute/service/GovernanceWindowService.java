package com.neighbortrade.module.dispute.service;

import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import static com.neighbortrade.module.dispute.repository.GovernanceRepository.*;
import static com.neighbortrade.module.dispute.service.GovernanceCaseService.*;

@Service
public class GovernanceWindowService {
    private final GovernanceCaseService cases;
    private final BusinessCalendarService calendar;
    public GovernanceWindowService(GovernanceCaseService cases,BusinessCalendarService calendar) { this.cases=cases;this.calendar=calendar; }
    public void open(String type,long owner,long user,String phase,Long notice,LocalDateTime start,int amount,boolean working) {
        if(!cases.store().rows("SELECT id FROM governance_windows WHERE owner_type=? AND owner_id=? AND subject_user_id=? AND phase=?",type,owner,user,phase).isEmpty())return;
        LocalDateTime due=working?calendar.addWorkingDays(start,amount):start.plusHours(amount);
        Long release=null;
        if(working) {
            int year=start.toInstant(ZoneOffset.UTC).atZone(ZoneId.of("Asia/Shanghai")).getYear();
            release=id(cases.store().one("SELECT id FROM business_calendar_releases WHERE calendar_year=?",year),"id");
        }
        cases.store().change("INSERT INTO governance_windows(id,owner_type,owner_id,subject_user_id,phase,start_notification_id,started_at,original_deadline_at,deadline_at,calendar_release_id) VALUES (?,?,?,?,?,?,?,?,?,?)",
            cases.generator().nextId(),type,owner,user,phase,notice,start,due,due,release);
    }
    @Transactional
    public void extend(AuthenticatedUser actor,long id,int amount,String reason) {
        extend(actor,id,amount,reason,null);
    }
    @Transactional
    public void extend(AuthenticatedUser actor,long id,int amount,String reason,Integer expected) {
        admin(actor);var head=cases.store().one("SELECT * FROM governance_windows WHERE id=?",id);
        var owner=cases.lockOwner(head.get("owner_type").toString(),id(head,"owner_id"));
        if ("DISPUTE_CASE".equals(head.get("owner_type"))) requireAssignedVersion(actor,owner,expected);
        var window=cases.store().one("SELECT * FROM governance_windows WHERE id=? FOR UPDATE",id);
        String phase=window.get("phase").toString();boolean working=Set.of("APPEAL_REVIEW","REEXAM_ACCEPT","REEXAM_REVIEW").contains(phase);
        if("ASSOCIATION_REVIEW".equals(phase))throw conflict("Use the association extension endpoint to keep temporary restriction and review deadlines aligned");
        if(!working && !Set.of("EVIDENCE","ASSOCIATION_REVIEW").contains(phase))throw conflict("This deadline cannot be extended");
        if(amount<1 || amount>(working?5:48))throw conflict("Extension exceeds the permitted limit");
        if(actor.id()==id(window,"subject_user_id"))throw conflict("An independent administrator is required");
        cases.extendWindow(actor,window,working?calendar.addWorkingDays(time(window,"deadline_at"),amount):time(window,"deadline_at").plusHours(amount),reason);
    }
    public void complete(String type,long owner,String phase) {
        cases.store().change("UPDATE governance_windows SET status='COMPLETED' WHERE owner_type=? AND owner_id=? AND phase=? AND status IN ('PENDING','OVERDUE')",type,owner,phase);
    }
    public void requireOpen(String type,long owner,long user,String phase) {
        var rows=cases.store().rows("SELECT * FROM governance_windows WHERE owner_type=? AND owner_id=? AND subject_user_id=? AND phase=?",type,owner,user,phase);
        if(rows.size()!=1 || !"PENDING".equals(rows.get(0).get("status")) || !cases.store().now().isBefore(time(rows.get(0),"deadline_at")))throw conflict("No active response window for this request");
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void expire(long id) {
        var head=cases.store().one("SELECT * FROM governance_windows WHERE id=?",id);
        cases.lockOwner(head.get("owner_type").toString(),id(head,"owner_id"));
        var window=cases.store().one("SELECT * FROM governance_windows WHERE id=? FOR UPDATE",id);
        if("PENDING".equals(window.get("status")) && !cases.store().now().isBefore(time(window,"deadline_at"))) {
            cases.store().change("UPDATE governance_windows SET status='OVERDUE' WHERE id=?",id);
            cases.audit(null,"GOVERNANCE_DEADLINE_OVERDUE",window.get("owner_type").toString(),id(window,"owner_id"),"windowId="+id+"; no automatic agreement, liability or termination");
        }
    }
}
