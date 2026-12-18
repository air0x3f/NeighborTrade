package com.neighbortrade.module.dispute.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.service.ProductImageStorage;
import com.neighbortrade.module.product.service.ImageValidationService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static com.neighbortrade.module.dispute.repository.GovernanceRepository.*;
import static com.neighbortrade.module.dispute.service.GovernanceCaseService.*;

@Service
public class EvidenceService {
    private final GovernanceCaseService cases; private final GovernanceWindowService windows;
    private final ProductImageStorage storage; private final ImageValidationService validation;
    public EvidenceService(GovernanceCaseService cases,GovernanceWindowService windows,ProductImageStorage storage,ImageValidationService validation) {
        this.cases=cases;this.windows=windows;this.storage=storage;this.validation=validation;
    }
    @Transactional
    public long upload(AuthenticatedUser actor,long caseId,String description,MultipartFile file) {
        var row=cases.lockCase(caseId);party(actor,cases.store().one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id")));
        cases.requireEvidenceWindow(caseId,actor.id());return storeFile(actor,caseId,false,description,file);
    }
    @Transactional
    public long uploadReview(AuthenticatedUser actor,long caseId,String description,LocalDateTime discovered,MultipartFile file) {
        var row=cases.lockCase(caseId);party(actor,cases.store().one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id")));discovery(discovered);
        if(cases.store().rows("SELECT id FROM case_decisions WHERE dispute_case_id=? AND is_final=1",caseId).isEmpty())throw conflict("A final decision is required for review evidence");
        return storeFile(actor,caseId,false,description,file);
    }
    @Transactional
    public long uploadAssociation(AuthenticatedUser actor,long caseId,String description,LocalDateTime discovered,MultipartFile file) {
        var row=cases.lockOwner("ACCOUNT_ASSOCIATION_CASE",caseId);associationParty(actor,row);
        if(discovered==null)windows.requireOpen("ACCOUNT_ASSOCIATION_CASE",caseId,actor.id(),"EVIDENCE");else { if(row.get("decided_by")==null)throw conflict("A final association decision is required for review evidence");discovery(discovered); }
        return storeFile(actor,caseId,true,description,file);
    }
    @Transactional
    public long associationStatement(AuthenticatedUser actor,long caseId,String content) {
        var row=cases.lockOwner("ACCOUNT_ASSOCIATION_CASE",caseId);associationParty(actor,row);
        windows.requireOpen("ACCOUNT_ASSOCIATION_CASE",caseId,actor.id(),"EVIDENCE");
        return storeBytes(actor,caseId,true,text(content,10000).getBytes(StandardCharsets.UTF_8),"text/plain","statement.txt","用户文字陈述；按本人提交原文保存，未认定其真实性","用户文字陈述");
    }
    @Transactional
    public long associationReviewReply(AuthenticatedUser actor,long review,String phase,String content) {
        var row=cases.lockOwner("ACCOUNT_ASSOCIATION_REEXAMINATION",review);var parent=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id(row,"association_case_id"));associationParty(actor,parent);
        String expected=actor.id()==id(row,"applicant_id")?"APPLICANT_REPLY":"COUNTERPARTY_REPLY";
        if(!expected.equals(phase))throw new ApiException(ErrorCode.FORBIDDEN);
        windows.requireOpen("ACCOUNT_ASSOCIATION_REEXAMINATION",review,actor.id(),phase);
        if(!"ACCOUNT_ASSOCIATION_REEXAMINATION".equals(cases.resolveOwner("REEXAMINATION",review)))throw conflict("Review ownership is ambiguous");
        long evidence=storeBytes(actor,id(parent,"id"),true,text(content,10000).getBytes(StandardCharsets.UTF_8),"text/plain","review-reply.txt","复审回应："+phase,"用户文字回应；不是平台核验事实");
        cases.store().change("INSERT INTO evidence_links(id,evidence_id,target_type,target_id,linked_by) VALUES (?,?,'REEXAMINATION',?,?)",cases.generator().nextId(),evidence,review,actor.id());
        windows.complete("ACCOUNT_ASSOCIATION_REEXAMINATION",review,phase);return evidence;
    }
    private void discovery(LocalDateTime discovered) {
        var now=cases.store().now();if(discovered==null || discovered.isAfter(now) || discovered.isBefore(now.minusDays(30)))throw conflict("Discovery must be within the past 30 days");
    }
    private long storeFile(AuthenticatedUser actor,long owner,boolean association,String description,MultipartFile file) {
        if(file==null || file.isEmpty())throw new ApiException(ErrorCode.VALIDATION_ERROR);
        if(file.getSize()>10L*1024*1024)throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE);
        try {
            byte[] bytes=file.getBytes();String mime;
            if(bytes.length>=5 && bytes[0]=='%' && bytes[1]=='P' && bytes[2]=='D' && bytes[3]=='F' && bytes[4]=='-') { EvidencePdfValidator.validate(bytes);mime="application/pdf"; }
            else mime=validation.validate(bytes).mimeType();
            String name=file.getOriginalFilename()==null?"evidence":file.getOriginalFilename().replace('\\','_').replace('/','_').replaceAll("[\\p{Cntrl}]","_");
            if(name.length()>255)name=name.substring(name.length()-255);
            return storeBytes(actor,owner,association,bytes,mime,name,text(description,10000),"用户上传材料；须经平台审查");
        } catch(java.io.IOException e) { throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE,"Evidence storage unavailable"); }
    }
    private long storeBytes(AuthenticatedUser actor,long owner,boolean association,byte[] bytes,String mime,String name,String description,String source) {
        try {
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            String key="case-evidence/"+(association?"association-":"dispute-")+owner+"/"+hash+"-"+UUID.randomUUID();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if(status==STATUS_ROLLED_BACK)try { storage.delete(key); } catch(java.io.IOException e) {
                        org.slf4j.LoggerFactory.getLogger(EvidenceService.class).error("Evidence rollback cleanup requires attention: {}",key);
                    }
                }
            });
            storage.store(key,bytes);long id=cases.generator().nextId();
            cases.store().change("INSERT INTO evidences(id,dispute_case_id,account_association_case_id,submitter_id,source_type,source_description,storage_provider,object_key,original_filename,mime_type,file_size_bytes,sha256,description) VALUES (?,?,?,?,'USER_UPLOAD',?,'LOCAL',?,?,?,?,?,?)",
                id,association?null:owner,association?owner:null,actor.id(),source,key,name,mime,bytes.length,hash,description);
            cases.audit(actor,"CASE_EVIDENCE_SUBMITTED","EVIDENCE",id,"owner="+owner+"; association="+association+"; sha256="+hash);return id;
        } catch(java.io.IOException|java.security.NoSuchAlgorithmException e) { throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE,"Evidence storage unavailable"); }
    }
    @org.springframework.beans.factory.annotation.Autowired
    private com.neighbortrade.common.contract.ChatEvidencePort chat;
    public Content download(AuthenticatedUser actor,long id) {
        var row=cases.store().one("SELECT * FROM evidences WHERE id=?",id);
        if("CHAT".equals(row.get("storage_provider")))return new Content(chat.export(actor,id), "application/x-ndjson");
        if(row.get("dispute_case_id")!=null)cases.detail(actor,id(row,"dispute_case_id"));
        else {
            var parent=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id(row,"account_association_case_id"));
            if(!isAdmin(actor))associationParty(actor,parent);
        }
        var content=storage.load("LOCAL",null,row.get("object_key").toString()).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));return new Content(content.bytes(),row.get("mime_type").toString());
    }
    @Transactional
    public void review(AuthenticatedUser actor,long id,String status,String reason) {
        review(actor,id,status,reason,null);
    }
    @Transactional
    public void review(AuthenticatedUser actor,long id,String status,String reason,Integer expected) {
        admin(actor);var head=cases.store().one("SELECT * FROM evidences WHERE id=?",id);
        if(head.get("dispute_case_id")!=null) { var row=cases.lockCase(id(head,"dispute_case_id"));independent(actor,cases.store().one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id")));requireAssignedVersion(actor,row,expected); }
        else { var parent=cases.lockOwner("ACCOUNT_ASSOCIATION_CASE",id(head,"account_association_case_id"));if(actor.id()==id(parent,"primary_user_id") || actor.id()==id(parent,"suspected_user_id"))throw new ApiException(ErrorCode.FORBIDDEN); }
        if(!Set.of("ACCEPTED","REJECTED").contains(status))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var current=cases.store().one("SELECT * FROM evidences WHERE id=? FOR UPDATE",id);
        if(status.equals(current.get("status")))return;
        if(!"SUBMITTED".equals(current.get("status")))throw conflict("Evidence was already reviewed with a different result");
        if(cases.store().change("UPDATE evidences SET status=? WHERE id=? AND status='SUBMITTED'",status,id)!=1)throw conflict("Evidence status changed");
        cases.audit(actor,"CASE_EVIDENCE_REVIEWED","EVIDENCE",id,"status="+status+"; reason="+abbreviate(reason,800));
    }
    static void associationParty(AuthenticatedUser actor,Map<String,Object> row) {
        if(actor==null || (actor.id()!=id(row,"primary_user_id") && actor.id()!=id(row,"suspected_user_id")))throw new ApiException(ErrorCode.FORBIDDEN);
    }
    public record Content(byte[] bytes,String mimeType) { }
}
