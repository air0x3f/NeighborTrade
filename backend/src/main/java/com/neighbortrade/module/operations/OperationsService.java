package com.neighbortrade.module.operations;

import com.fasterxml.jackson.databind.JsonNode;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import static com.neighbortrade.common.api.ErrorCode.*;

@Service
public class OperationsService {
    final JdbcTemplate db;
    public OperationsService(JdbcTemplate db){this.db=db;}
    static void check(boolean ok,ErrorCode code){if(!ok)throw new ApiException(code);}
    static void valid(boolean ok){check(ok,VALIDATION_ERROR);}
    static void access(AuthenticatedUser u,String... roles){
        check(u!=null && Arrays.stream(roles).anyMatch(u.roles()::contains),FORBIDDEN);
    }
    static boolean admin(AuthenticatedUser u){return u.roles().contains("ADMIN");}
    static void ops(AuthenticatedUser u){access(u,"ADMIN","OPERATOR");}
    static long number(JsonNode n,String k){
        var x=n.path(k);
        if(x.isMissingNode()||x.isNull()||"".equals(x.asText()) && x.isTextual())return 0;
        valid(x.asText().matches("[0-9]{1,19}"));
        try{return Long.parseLong(x.asText());}catch(NumberFormatException ex){throw new ApiException(VALIDATION_ERROR);}
    }
    static Long optional(long x){return x==0?null:x;}
    static String field(JsonNode n,String k,int max){
        var x=n.path(k);
        valid(x.isTextual()&&!x.asText().isBlank()&&x.asText().length()<=max);
        return x.asText().strip();
    }
    static long id(Map<String,Object> r,String k){return r.get(k)==null?0:Long.parseLong(r.get(k).toString());}
    long count(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
    Map<String,Object> one(String sql,Object... args){
        var rows=db.queryForList(sql,args);
        check(rows.size()==1,NOT_FOUND);return rows.get(0);
    }
    static int offset(int page){valid(page>=0&&page<10000);return page*20;}
    static LocalDateTime utc(String text){
        try{return LocalDateTime.ofInstant(Instant.parse(text),ZoneOffset.UTC);}
        catch(DateTimeException ex){throw new ApiException(VALIDATION_ERROR);}
    }
    private static String digest(JsonNode data){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(data.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static void permission(AuthenticatedUser u,String action){
        switch(action){
            case "SAVE","PUBLISH","WITHDRAW" -> ops(u);
            case "JOIN","LEAVE","READ","REPORT","APPEAL" -> access(u,"USER");
            default -> access(u,"ADMIN");
        }
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long execute(AuthenticatedUser u,JsonNode data){
        String action=field(data,"action",32), key=field(data,"key",36);
        valid(key.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"));
        permission(u,action);
        long actor=u.id(),target=number(data,"id"),version=number(data,"version");
        // Key order is not part of the command. All supported payloads are flat.
        var canonical=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        var names=new TreeSet<String>();
        data.fieldNames().forEachRemaining(names::add);
        for(String name:names){
            valid(data.get(name).isValueNode());
            canonical.set(name,data.get(name));
        }
        String hash=digest(canonical);
        one("SELECT id FROM users WHERE id=? FOR UPDATE",actor);
        var history=db.queryForList("SELECT fingerprint,result_id FROM ops_commands WHERE actor=? AND request_id=?",actor,key);
        if(!history.isEmpty()){
            var recorded=history.get(0).get("fingerprint");
            check(hash.equals(recorded)||digest(data).equals(recorded),CONFLICT);
            return id(history.get(0),"result_id");
        }
        long result=switch(action){
            case "CATEGORY" -> category(data,target,version);
            case "SAVE","PUBLISH","WITHDRAW" -> content(u,data,action,target,version);
            case "READ","JOIN","LEAVE" -> participate(u,action,target,version,number(data,"mine"));
            case "REPORT" -> report(u,data,target);
            case "CLAIM","TRANSFER","DECIDE","APPEAL" -> handle(u,data,action,target,version);
            default -> throw new ApiException(VALIDATION_ERROR);
        };
        db.update("INSERT INTO ops_commands(actor,request_id,fingerprint,action_code,target,summary,result_id) VALUES(?,?,?,?,?,?,?)",
            actor,key,hash,action,target,"revision="+version+";result="+result+";to="+number(data,"to"),result);
        return result;
    }
    public Map<String,Object> categories(AuthenticatedUser u,long target){
        access(u,"ADMIN");
        return Map.of("revision",count("SELECT revision FROM ops_catalog"),"nodes",db.queryForList("""
            SELECT CAST(id AS CHAR) id,CAST(parent_id AS CHAR) parentId,name,sort_order sortOrder,is_active active
            FROM categories ORDER BY sort_order,categories.id
            """),"products",count("SELECT COUNT(*) FROM products WHERE category_id=?",target),
            "children",count("SELECT COUNT(*) FROM categories WHERE parent_id=?",target),
            "demands",count("SELECT COUNT(*) FROM demands WHERE category_id=?",target));
    }
    private long category(JsonNode n,long target,long version){
        check(count("SELECT revision FROM ops_catalog WHERE singleton=1 FOR UPDATE")==version,CONFLICT);
        String name=field(n,"name",80);
        long parent=number(n,"parentId"),order=number(n,"sortOrder");
        valid(order<100000 && n.path("active").isBoolean());
        boolean enabled=n.get("active").asBoolean();
        long at=parent;
        Set<Long> seen=new HashSet<>();
        while(at!=0){
            valid(at!=target&&seen.add(at)&&seen.size()<=16);
            at=id(one("SELECT parent_id FROM categories WHERE id=? AND is_active=1",at),"parent_id");
        }
        check(count("SELECT COUNT(*) FROM categories WHERE name=? AND id<>?",name,target)==0,CONFLICT);
        if(target==0){
            target=count("SELECT COALESCE(MAX(id),0)+1 FROM categories");
            db.update("INSERT INTO categories(id,category_code,name,sort_order,parent_id,is_active) VALUES(?,?,?,?,?,?)",
                    target,"OPS_"+target,name,order,optional(parent),enabled);
        }else{
            if(!enabled){
                check(count("SELECT COUNT(*) FROM categories WHERE parent_id=? AND is_active=1",target)==0,CONFLICT);
                // Do not invalidate the public detail or image paths of active listings.
                check(db.queryForList("SELECT id FROM products WHERE category_id=? AND listing_status='LISTED' LIMIT 1 FOR UPDATE",target).isEmpty(),CONFLICT);
            }
            check(db.update("UPDATE categories SET name=?,parent_id=?,sort_order=?,is_active=? WHERE id=?",
                    name,optional(parent),order,enabled,target)==1,NOT_FOUND);
        }
        db.update("UPDATE ops_catalog SET revision=revision+1 WHERE singleton=1");
        return target;
    }
    private String visible(long uid){
        return " FROM products p JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id WHERE "
            +ProductVisibilityPolicy.PUBLIC_VISIBILITY_SQL+" AND "+ProductVisibilityPolicy.scope(uid);
    }
    private void validateTargets(long actor,long space,long spot,long product){
        if(space>0)one("SELECT id FROM local_spaces WHERE id=? AND active=1 FOR UPDATE",space);
        if(spot>0)one("SELECT id FROM public_spots WHERE id=? AND space_id=? AND active=1 AND (closed_until IS NULL OR closed_until<=UTC_TIMESTAMP()) FOR UPDATE",spot,space);
        if(product>0)one("SELECT p.id"+visible(actor)+" AND p.id=? AND p.members_only=0 AND NOT EXISTS(SELECT 1 FROM reservations WHERE active_product_id=p.id)",product);
    }
    private long content(AuthenticatedUser u,JsonNode n,String action,long target,long version){
        long actor=u.id();
        if(!action.equals("SAVE")){
            var r=one("SELECT * FROM ops_content WHERE id=? FOR UPDATE",target);
            check(admin(u)||id(r,"author")==actor,FORBIDDEN);
            check(id(r,"revision")==version,CONFLICT);
            boolean publish=action.equals("PUBLISH");
            check(publish!=r.get("state").equals("LIVE"),CONFLICT);
            if(publish)validateTargets(actor,id(r,"space_id"),id(r,"spot_id"),id(r,"product_id"));
            check(db.update("UPDATE ops_content SET state=?,revision=revision+1 WHERE id=? AND (?=0 OR ends>UTC_TIMESTAMP())",
                publish?"LIVE":"WITHDRAWN",target,publish)==1,CONFLICT);
            return target;
        }
        valid(target==0&&version==0);
        String kind=field(n,"kind",10),audience=field(n,"audience",12);
        valid(Set.of("NOTICE","EVENT","FEATURE").contains(kind)&&Set.of("ALL","ADMIN","OPERATOR","USER","AUDITOR").contains(audience));
        var start=utc(field(n,"start",40));var end=utc(field(n,"end",40));
        valid(start.isBefore(end)&&end.isAfter(LocalDateTime.now(ZoneOffset.UTC))&&end.getYear()<9999&&start.getYear()>=2000);
        long space=number(n,"spaceId"),spot=number(n,"spotId"),product=number(n,"productId"),capacity=number(n,"capacity"),weight=number(n,"weight");
        valid(weight<=999&&capacity<=10000&&(kind.equals("EVENT")?space>0&&spot>0&&capacity>0:spot==0));
        valid(kind.equals("FEATURE")||product==0);
        validateTargets(actor,space,spot,product);
        db.update("""
             INSERT INTO ops_content(kind,title,body,audience,space_id,spot_id,product_id,starts,ends,weight,capacity,author)
             VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
             """,kind,field(n,"title",80),field(n,"body",1000),audience,optional(space),optional(spot),optional(product),start,end,weight,capacity,actor);
        return count("SELECT LAST_INSERT_ID()");
    }
    private String eligible(long viewer){
        return """
         c.state='LIVE' AND c.starts<=UTC_TIMESTAMP(3) AND c.ends>UTC_TIMESTAMP(3)
         AND (c.audience='ALL' OR EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON ur.role_id=r.id
              WHERE ur.user_id=%1$d AND r.role_code=c.audience))
         AND (c.space_id IS NULL OR EXISTS(SELECT 1 FROM space_members sm JOIN local_spaces l ON l.id=sm.space_id
              WHERE sm.space_id=c.space_id AND l.active=1 AND sm.state='JOINED' AND sm.user_id=%1$d))
         AND (c.spot_id IS NULL OR EXISTS(SELECT 1 FROM public_spots ps WHERE ps.id=c.spot_id AND ps.active=1
             AND ps.space_id=c.space_id AND (ps.closed_until IS NULL OR ps.closed_until<=UTC_TIMESTAMP())))
         AND (c.product_id IS NULL OR c.product_id IN (SELECT p.id %2$s AND p.members_only=0
             AND NOT EXISTS(SELECT 1 FROM reservations rr WHERE rr.active_product_id=p.id)))
         """.formatted(viewer,visible(viewer));
    }
    public List<Map<String,Object>> feed(AuthenticatedUser u,int page,String kind){
        long viewer=u==null?0:u.id();
        valid(Set.of("ALL","FEATURE","EVENT","NOTICE").contains(kind));
        return db.queryForList("""
          SELECT CAST(c.id AS CHAR) id,c.kind,c.title,c.body,c.revision,c.capacity,c.ends,
            CAST(c.product_id AS CHAR) productId,ps.name spot,l.name community,
            a.state participation,COALESCE(a.revision,0) mine,
            (SELECT COUNT(*) FROM ops_participation ap WHERE ap.content_id=c.id AND ap.state='JOINED') joinedCount
          FROM ops_content c LEFT JOIN public_spots ps ON ps.id=c.spot_id LEFT JOIN local_spaces l ON l.id=c.space_id
          LEFT JOIN ops_participation a ON a.content_id=c.id AND a.user_id=? WHERE
          """+eligible(viewer)+" AND (?='ALL' OR c.kind=?) ORDER BY c.weight DESC,c.starts DESC,c.id DESC LIMIT 20 OFFSET ?",viewer,kind,kind,offset(page));
    }
    public List<Map<String,Object>> contentList(AuthenticatedUser u,int page){
        ops(u);
        return db.queryForList("""
            SELECT CAST(id AS CHAR) id,kind,title,body,state,revision,audience,starts,ends,weight,capacity,
              CAST(space_id AS CHAR) spaceId,CAST(product_id AS CHAR) productId,CAST(spot_id AS CHAR) spotId,
              CASE WHEN ends<=UTC_TIMESTAMP() THEN 'EXPIRED' WHEN starts>UTC_TIMESTAMP() THEN 'SCHEDULED' ELSE 'CURRENT' END phase
            FROM ops_content WHERE author=? OR ? ORDER BY ops_content.id DESC LIMIT 20 OFFSET ?
            """,u.id(),admin(u),offset(page));
    }
    private long participate(AuthenticatedUser u,String action,long target,long version,long mine){
        long uid=u.id();
        var r=one("SELECT * FROM ops_content WHERE id=? FOR UPDATE",target);
        check(id(r,"revision")==version,CONFLICT);
        boolean read=action.equals("READ"),leave=action.equals("LEAVE");
        valid((read?"NOTICE":"EVENT").equals(r.get("kind")));
        if(!leave){
            validateTargets(uid,id(r,"space_id"),id(r,"spot_id"),0);
            if(id(r,"space_id")>0)one("SELECT user_id FROM space_members WHERE space_id=? AND user_id=? AND state='JOINED' FOR UPDATE",id(r,"space_id"),uid);
            check(count("SELECT COUNT(*) FROM ops_content c WHERE c.id=? AND "+eligible(uid),target)==1,FORBIDDEN);
        }
        var rows=db.queryForList("SELECT state,revision FROM ops_participation WHERE content_id=? AND user_id=?",target,uid);
        boolean joined=!rows.isEmpty()&&"JOINED".equals(rows.get(0).get("state"));
        check(mine==(rows.isEmpty()?0:id(rows.get(0),"revision")),CONFLICT);
        if(read&&!rows.isEmpty())return target;
        check(leave==joined,CONFLICT);
        if(!read&&!leave)check(count("SELECT COUNT(*) FROM ops_participation WHERE content_id=? AND state='JOINED'",target)<id(r,"capacity"),CONFLICT);
        db.update("""
            INSERT INTO ops_participation(content_id,user_id,state) VALUES(?,?,?)
            ON DUPLICATE KEY UPDATE state=?,revision=revision+1
            """,target,uid,read?"READ":leave?"LEFT":"JOINED",leave?"LEFT":"JOINED");
        return target;
    }
    private long report(AuthenticatedUser u,JsonNode n,long target){
        boolean product="PRODUCT".equals(field(n,"kind",10));
        valid(product||"USER".equals(n.path("kind").asText()));
        long subject=product?id(one("SELECT p.seller_id"+visible(u.id())+" AND p.id=?",target),"seller_id"):
                id(one("SELECT id FROM users WHERE id=? AND status='ACTIVE'",target),"id");
        valid(subject!=u.id());
        check(count("SELECT COUNT(*) FROM ops_reports WHERE reporter=? AND subject=? AND object_id=?",u.id(),subject,product?target:0)==0,CONFLICT);
        db.update("INSERT INTO ops_reports(reporter,subject,product_id,reason) VALUES(?,?,?,?)",u.id(),subject,product?target:null,field(n,"reason",500));
        return count("SELECT LAST_INSERT_ID()");
    }
    private long handle(AuthenticatedUser u,JsonNode n,String action,long target,long version){
        var r=one("SELECT * FROM ops_reports WHERE id=? FOR UPDATE",target);
        long uid=u.id(),owner=id(r,"assigned");
        check(version==id(r,"revision"),CONFLICT);
        if("APPEAL".equals(action)){
            check(uid==id(r,"reporter"),FORBIDDEN);
            check("CLOSED".equals(r.get("state"))&&r.get("appeal")==null,CONFLICT);
            db.update("UPDATE ops_reports SET state='APPEAL',appeal=?,previous_owner=assigned,assigned=NULL,revision=revision+1 WHERE id=?",field(n,"reason",500),target);
            return target;
        }
        independent(uid,r);
        check(!"CLOSED".equals(r.get("state")),CONFLICT);
        if("CLAIM".equals(action)){
            check(owner==0,CONFLICT);
            db.update("UPDATE ops_reports SET assigned=?,state='CLAIMED',revision=revision+1 WHERE id=?",uid,target);
        }else{
            check(owner==uid,FORBIDDEN);
            if("TRANSFER".equals(action)){
                long to=number(n,"to");independent(to,r);valid(to!=uid);
                check(count("""
                  SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles a ON a.id=ur.role_id
                  WHERE u.id=? AND u.status='ACTIVE' AND a.role_code='ADMIN'
                  """,to)==1,FORBIDDEN);
                db.update("UPDATE ops_reports SET assigned=?,revision=revision+1 WHERE id=?",to,target);
            }else{
                String col=r.get("appeal")==null?"decision":"final_note";
                db.update("UPDATE ops_reports SET "+col+"=?,state='CLOSED',resolved=UTC_TIMESTAMP(3),revision=revision+1 WHERE id=?",field(n,"reason",500),target);
            }
        }
        return target;
    }
    private void independent(long uid,Map<String,Object> r){
        check(uid!=id(r,"reporter")&&uid!=id(r,"subject")&&uid!=id(r,"previous_owner"),FORBIDDEN);
    }
    public List<Map<String,Object>> reports(AuthenticatedUser u,boolean desk,int page){
        if(desk)access(u,"ADMIN");else access(u,"USER");
        return db.queryForList("""
          SELECT CAST(id AS CHAR) id,CAST(product_id AS CHAR) productId,CAST(subject AS CHAR) subject,state,revision,
             (assigned=?) owned,IF(reporter=? OR assigned=?,reason,NULL) reason,
             IF(reporter=? OR assigned=?,decision,NULL) decision,IF(reporter=? OR assigned=?,appeal,NULL) appeal,
             IF(reporter=? OR assigned=?,final_note,NULL) finalNote
          FROM ops_reports WHERE
          """+(desk?"reporter<>? AND subject<>? AND NOT(previous_owner<=>?) AND state<>'CLOSED'":"reporter=? AND ?=?")
          +" ORDER BY ops_reports.id DESC LIMIT 20 OFFSET ?",u.id(),u.id(),u.id(),u.id(),u.id(),u.id(),u.id(),u.id(),u.id(),u.id(),u.id(),u.id(),offset(page));
    }

    Map<String,Object> queue(AuthenticatedUser u){
        var result=new LinkedHashMap<String,Object>();
        result.put("products",count("SELECT COUNT(*) FROM products WHERE audit_status='PENDING' AND seller_id<>?",u.id()));
        result.put("avatars",count("SELECT COUNT(*) FROM avatar_versions WHERE state='PENDING' AND user_id<>?",u.id()));
        if(admin(u)){
            result.put("spaces",count("SELECT COUNT(*) FROM space_members WHERE (state='PENDING' OR verification='PENDING') AND user_id<>?",u.id()));
            result.put("demands",count("SELECT COUNT(*) FROM demands WHERE state='PENDING_REVIEW' AND owner_id<>?",u.id()));
            result.put("chat",count("SELECT COUNT(*) FROM chat_reports WHERE state IN ('PENDING','PROCESSING','MORE') AND reporter<>? AND accused<>?",u.id(),u.id()));
            result.put("reports",count("SELECT COUNT(*) FROM ops_reports WHERE state<>'CLOSED' AND reporter<>? AND subject<>? AND NOT(previous_owner<=>?)",u.id(),u.id(),u.id()));
        }
        return result;
    }
    Map<String,Object> health(){
        var stats=new LinkedHashMap<String,Object>();
        stats.put("tasks",db.queryForList("SELECT status,COUNT(*) total FROM scheduled_tasks GROUP BY status"));
        stats.put("notices",db.queryForList("SELECT delivery_status status,COUNT(*) total FROM notifications GROUP BY delivery_status"));
        stats.put("retry",count("SELECT COUNT(*) FROM scheduled_tasks WHERE status IN ('PENDING','RUNNING') AND attempt_count>0"));
        return stats;
    }
}
