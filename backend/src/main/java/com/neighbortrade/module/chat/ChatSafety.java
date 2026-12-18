package com.neighbortrade.module.chat;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import com.neighbortrade.module.dispute.service.GovernanceCaseService;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.common.contract.ChatEvidencePort;
import java.nio.charset.StandardCharsets;
import static com.neighbortrade.module.chat.ChatStore.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ChatSafety implements ChatEvidencePort {
    private final ChatStore s;
    private final GovernanceCaseService cases;
    private final NotificationOutboxService notices;
    public ChatSafety(ChatStore s,GovernanceCaseService cases,NotificationOutboxService notices){
        this.s=s;this.cases=cases;this.notices=notices;
    }
    public record Selection(long peer,List<Long> sequences,String reason,String category,boolean block){}
    public record Resolution(int version,String result,String note){}
    private void audit(long actor,String action,Long report,Long evidence){
        s.db().update("INSERT INTO chat_audit(id,actor,purpose,report_id,evidence_id) VALUES(?,?,?,?,?)",s.next(),actor,action,report,evidence);
    }
    static final String FIELDS="""
        SELECT m.id,m.thread_id AS threadId,m.author AS authorId,m.seq,m.kind,m.body,m.card,
        m.product_id AS productId,m.trade_id AS tradeId,m.sent,b.sha
        FROM chat_messages m LEFT JOIN chat_media b ON b.message_id=m.id
        """;
    // An explicit trade always takes priority over a pre-reservation product reference.
    static final String RELATED="""
        (m.trade_id=? OR (m.trade_id IS NULL AND m.product_id=? AND m.sent<=?))
        """;
    private Map<String,Object> context(AuthenticatedUser a,long caseId,boolean lock){
        var row=lock?cases.lockCase(caseId):s.one("SELECT * FROM dispute_cases WHERE id=?",caseId);
        var trade=s.one("SELECT * FROM reservations WHERE id=?",num(row,"reservation_id"));
        GovernanceCaseService.party(a,trade);
        cases.requireEvidenceWindow(caseId,a.id());
        return trade;
    }
    public Map<String,Object> candidates(AuthenticatedUser a,long caseId,String q,LocalDate day,long before){
        require(q.length()<=100);
        var r=context(a,caseId,false);
        long other=a.id()==num(r,"buyer_id")?num(r,"seller_id"):num(r,"buyer_id");
        var thread=s.thread(a.id(),other,false);
        return Map.of("peerId",other,"items",s.rows(FIELDS+" WHERE m.thread_id=? AND m.recalled IS NULL AND "+RELATED+"""
            AND m.seq<? AND (?='' OR LOCATE(?,m.body)>0) AND (? IS NULL OR DATE(m.sent)=?)
            ORDER BY m.seq DESC LIMIT 40
            """,thread,r.get("id"),r.get("product_id"),r.get("created_at"),before,q,q,day,day));
    }
    private List<String> freeze(long me,long thread,Selection form,Map<String,Object> trade){
        var ids=form.sequences;
        require(ids!=null && !ids.isEmpty() && ids.size()<=20 && ids.stream().noneMatch(Objects::isNull) && new HashSet<>(ids).size()==ids.size());
        var result=new ArrayList<String>();
        boolean offense=false;
        for(long seq:ids.stream().sorted().toList()){
            var row=trade==null?
                s.one(FIELDS+" WHERE m.thread_id=? AND m.seq=? AND m.recalled IS NULL",thread,seq):
                s.one(FIELDS+" WHERE m.thread_id=? AND m.seq=? AND m.recalled IS NULL AND "+RELATED,thread,seq,trade.get("id"),trade.get("product_id"),trade.get("created_at"));
            if(row.get("authorId")!=null && num(row,"authorId")==form.peer)offense=true;
            row.put("submittedById",me);row.put("source","PLATFORM_RECORD");
            result.add(s.encode(row));
        }
        allow(trade!=null || offense);
        return result;
    }
    private void store(List<String> records,Long report,Long evidence){
        for(String json:records){
            try {
                long id=s.json().readTree(json).get("id").asLong();
                s.db().update("INSERT INTO chat_records VALUES(?,?,?,?,?,?)",s.next(),id,report,evidence,json,sha(json.getBytes(StandardCharsets.UTF_8)));
            } catch(java.io.IOException e){throw new IllegalStateException(e);}
        }
    }
    public long submit(AuthenticatedUser a,long caseId,Selection form){
        var r=context(a,caseId,true);
        allow(form.peer!=a.id() && GovernanceCaseService.parties(r).contains(form.peer));
        Long thread=s.thread(a.id(),form.peer,true);allow(thread!=null);
        var snapshots=freeze(a.id(),thread,form,r);
        byte[] bytes=String.join("\n",snapshots).getBytes(StandardCharsets.UTF_8);
        cases.requireEvidenceWindow(caseId,a.id());
        long id=s.next();
        s.db().update("""
            INSERT INTO evidences(id,dispute_case_id,submitter_id,source_type,source_description,storage_provider,object_key,
            original_filename,mime_type,file_size_bytes,sha256,description)
            VALUES(?,?,?,'PLATFORM_RECORD','站内聊天记录','CHAT',?, 'chat.jsonl','application/x-ndjson',?,?,?)
            """,id,caseId,a.id(),"chat/"+id,bytes.length,sha(bytes),text(form.reason,800));
        store(snapshots,null,id);
        audit(a.id(),"SUBMIT",null,id);
        cases.audit(a,"CASE_EVIDENCE_SUBMITTED","EVIDENCE",id,"chat records="+snapshots.size());
        return id;
    }
    public long report(AuthenticatedUser a,Selection form){
        long me=a.id();s.pair(me,form.peer);
        require(form.category!=null && Set.of("SPAM","ABUSE","FRAUD","PRIVACY","ILLEGAL","OTHER").contains(form.category));
        var thread=s.thread(me,form.peer,true);allow(thread!=null);
        var records=freeze(me,thread,form,null);
        String key=s.hash(List.of(me,thread,form.sequences.stream().sorted().toList()));
        conflict(s.count("SELECT COUNT(*) FROM chat_reports WHERE dedupe=?",key)==0);
        limit(s.count("SELECT COUNT(*) FROM chat_reports WHERE reporter=? AND created>UTC_TIMESTAMP(3)-INTERVAL 1 HOUR",me)<8);
        long id=s.next();
        s.db().update("INSERT INTO chat_reports(id,thread_id,reporter,accused,category,reason,dedupe) VALUES (?,?,?,?,?,?,?)",
            id,thread,me,form.peer,form.category,text(form.reason,800),key);
        store(records,id,null);
        if(form.block)s.block(me,form.peer,true);
        audit(me,"REPORT",id,null);
        return id;
    }
    public List<Map<String,Object>> list(AuthenticatedUser a,boolean admin,String state,String category,int page){
        require(page>=0 && page<=10000);
        if(admin)GovernanceCaseService.admin(a);
        return s.rows("""
            SELECT id,category,state,created,version,(assigned=?) AS mine
            """+(admin?"":",accused AS peerId,decision,reason")+" FROM chat_reports WHERE "+
            (admin?"reporter<>? AND accused<>?":"reporter=? AND reporter=?")+
            " AND (?='' OR state=?) AND (?='' OR category=?) ORDER BY created DESC,id DESC LIMIT 20 OFFSET ?",
            a.id(),a.id(),a.id(),state,state,category,category,20*page);
    }
    private Map<String,Object> task(AuthenticatedUser a,long report){
        GovernanceCaseService.admin(a);
        var row=s.one("SELECT * FROM chat_reports WHERE id=? FOR UPDATE",report);
        allow(num(row,"reporter")!=a.id() && num(row,"accused")!=a.id());
        return row;
    }
    public void process(AuthenticatedUser a,long id,Resolution action){
        var row=task(a,id);
        conflict(action.version==num(row,"version"));
        boolean claim="PROCESSING".equals(action.result);
        if(claim)conflict("PENDING".equals(row.get("state")));
        else{
            require(action.result!=null && Set.of("RESOLVED","DISMISSED","DUPLICATE","MORE").contains(action.result));
            allow(row.get("assigned")!=null && num(row,"assigned")==a.id());
            conflict("PROCESSING".equals(row.get("state")));
        }
        s.db().update("UPDATE chat_reports SET state=?,assigned=?,decision=?,version=version+1 WHERE id=?",action.result,a.id(),claim?null:text(action.note,800),id);
        audit(a.id(),action.result,id,null);
        if(!claim)notices.publishBusiness("USER",num(row,"reporter"),num(row,"reporter"),"CHAT_REPORT_RESULT","聊天举报有新进度","请在消息中心的举报记录查看处理结果。","chat-report:"+id+":"+action.version);
    }
    public void supplement(AuthenticatedUser a,long id,String note){
        var row=s.one("SELECT reporter,state,reason FROM chat_reports WHERE id=? FOR UPDATE",id);
        allow(num(row,"reporter")==a.id());conflict("MORE".equals(row.get("state")));
        require(row.get("reason").toString().length()+text(note,400).length()<=790);
        s.db().update("UPDATE chat_reports SET state='PROCESSING',reason=CONCAT(reason,' / 补充 ',?),version=version+1 WHERE id=?",text(note,400),id);
        audit(a.id(),"SUPPLEMENT",id,null);
    }
    private void scope(AuthenticatedUser a,Long report,Long evidence){
        require((report==null)!=(evidence==null));
        if(report!=null){
            var row=task(a,report);
            allow(row.get("assigned")!=null && num(row,"assigned")==a.id());
        }else{
            var row=s.one("""
                SELECT c.assigned_auditor_id,r.buyer_id,r.seller_id FROM evidences e
                JOIN dispute_cases c ON c.id=e.dispute_case_id JOIN reservations r ON r.id=c.reservation_id
                WHERE e.id=? AND e.storage_provider='CHAT'
                """,evidence);
            if(!GovernanceCaseService.parties(row).contains(a.id())){
                GovernanceCaseService.admin(a);
                allow(row.get("assigned_auditor_id")!=null && num(row,"assigned_auditor_id")==a.id());
            }
        }
    }
    public Map<String,Object> view(AuthenticatedUser a,Long report,Long evidence){
        scope(a,report,evidence);
        audit(a.id(),"VIEW",report,evidence);
        var result=new HashMap<String,Object>();
        result.put("records",s.rows("""
            SELECT id,snapshot,digest FROM chat_records WHERE report_id=? OR evidence_id=? ORDER BY id
            """,report,evidence));
        if(report!=null){
            result.put("report",s.one("SELECT reason,decision,state,category,version FROM chat_reports WHERE id=?",report));
            result.put("audit",s.rows("SELECT actor AS actorId,purpose,created FROM chat_audit WHERE report_id=? ORDER BY id",report));
        }
        return result;
    }
    public byte[] picture(AuthenticatedUser a,long id){
        var r=s.one("SELECT * FROM chat_records WHERE id=?",id);
        Long report=r.get("report_id")==null?null:num(r,"report_id");
        Long evidence=r.get("evidence_id")==null?null:num(r,"evidence_id");
        scope(a,report,evidence);
        audit(a.id(),"PICTURE",report,evidence);
        return (byte[])s.one("SELECT original FROM chat_media WHERE message_id=?",r.get("message_id")).get("original");
    }
    public byte[] export(AuthenticatedUser a,long id){
        scope(a,null,id);audit(a.id(),"DOWNLOAD",null,id);
        byte[] bytes=String.join("\n",s.db().queryForList("SELECT snapshot FROM chat_records WHERE evidence_id=? ORDER BY id",String.class,id)).getBytes(StandardCharsets.UTF_8);
        conflict(s.one("SELECT sha256 FROM evidences WHERE id=?",id).get("sha256").equals(sha(bytes)));
        return bytes;
    }
}
