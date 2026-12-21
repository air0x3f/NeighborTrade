package com.neighbortrade.module.product.spaces;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/spaces")
public class SpaceController {
    private final JdbcTemplate db;
    private final SnowflakeIdGenerator ids;
    private final NotificationOutboxService notices;

    public SpaceController(JdbcTemplate db,SnowflakeIdGenerator ids,NotificationOutboxService notices){
        this.db=db;this.ids=ids;this.notices=notices;
    }
    static ApiResponse<Object> ok(Object o){return ApiResponse.success(JsonProjection.view(o));}
    static void require(boolean condition){
        if(!condition)throw new ApiException(ErrorCode.CONFLICT,"状态已变化或条件不满足，请刷新核对");
    }
    static int offset(int page){require(page>=0&&page<=100000);return page*20;}
    void audit(long actor,long target,String event){
        db.update("INSERT INTO space_actions(id,actor,target,action) VALUES (?,?,?,?)",ids.nextId(),actor,target,event);
    }
    @GetMapping
    public ApiResponse<Object> list(@AuthenticationPrincipal AuthenticatedUser actor,@RequestParam(defaultValue="") String q,
          @RequestParam(defaultValue="") String kind,@RequestParam(defaultValue="false") boolean mine,@RequestParam(defaultValue="0") int page){
        return ok(db.queryForList("""
          SELECT s.*,m.state,m.verification,m.preferred,m.revision AS member_revision
          FROM local_spaces s LEFT JOIN space_members m ON m.space_id=s.id AND m.user_id=?
          WHERE (s.active OR m.user_id IS NOT NULL OR ?) AND (?='' OR s.kind=?)
          AND LOCATE(?,CONCAT(s.name,s.area))>0 AND (NOT ? OR m.state='JOINED' AND s.active)
          ORDER BY m.preferred DESC,s.active DESC,s.id LIMIT 21 OFFSET ?
          """,actor==null?0:actor.id(),actor!=null&&actor.roles().contains("ADMIN"),kind,kind,q,mine,offset(page)));
    }

    public record Space(Long id,int revision,@NotBlank @Size(max=80) String name,
      @NotNull @Pattern(regexp="SCHOOL|CAMPUS|ESTATE") String kind,@NotBlank @Size(max=80) String area,
      @NotNull @Size(max=500) String description,@Min(-90) @Max(90) double lat,@Min(-180) @Max(180) double lng,boolean active){}
    @PostMapping @PreAuthorize("hasRole('ADMIN')") @Transactional
    public ApiResponse<Object> save(@AuthenticationPrincipal AuthenticatedUser a,@RequestBody @Valid Space s){
        long id=s.id==null?ids.nextId():s.id;
        if(s.id==null)db.update("INSERT INTO local_spaces(id,name,kind,area,description,lat,lng,active) VALUES (?,?,?,?,?,?,?,?)",
            id,s.name,s.kind,s.area,s.description,s.lat,s.lng,s.active);
        else require(db.update("UPDATE local_spaces SET name=?,kind=?,area=?,description=?,lat=?,lng=?,active=?,revision=revision+1 WHERE id=? AND revision=?",
            s.name,s.kind,s.area,s.description,s.lat,s.lng,s.active,id,s.revision)==1);
        audit(a.id(),id,s.active?"SPACE_SAVE":"SPACE_DISABLE");
        if(!s.active)alert("b.space_id",id,s.revision);
        return ok(Map.of("id",id));
    }

    @GetMapping("/requests") @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Object> requests(@RequestParam(defaultValue="0") int page){
        return ok(db.queryForList("""
          SELECT m.space_id,m.user_id,s.name,m.state,m.verification,m.evidence,m.revision
          FROM space_members m JOIN local_spaces s ON s.id=m.space_id AND s.active
          WHERE m.state='PENDING' OR m.verification='PENDING' ORDER BY m.space_id,m.user_id LIMIT 21 OFFSET ?
          """,offset(page)));
    }
    public record Change(@NotNull String action,int revision,Long target,@Size(max=120) String evidence){}
    @PostMapping("/{space}/membership") @Transactional @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ApiResponse<Object> change(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long space,@RequestBody @Valid Change c){
        long user=a.id();
        boolean review=Set.of("ALLOW","DENY","VERIFY","DECLINE").contains(c.action);
        if(review){
            if(!a.roles().contains("ADMIN")||c.target==null||c.target==user)throw new ApiException(ErrorCode.FORBIDDEN);
            user=c.target;
        }else if(c.target!=null||!a.roles().contains("USER"))throw new ApiException(ErrorCode.FORBIDDEN);
        require(!db.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE",user).isEmpty());
        require(!db.queryForList("SELECT id FROM local_spaces WHERE id=? AND (active OR ?) FOR SHARE",space,Set.of("EXIT","REVOKE","WITHDRAW").contains(c.action)).isEmpty());
        var rows=db.queryForList("SELECT * FROM space_members WHERE space_id=? AND user_id=? FOR UPDATE",space,user);
        if(rows.isEmpty()){
            require("APPLY".equals(c.action)&&c.revision==0);
            db.update("INSERT INTO space_members(space_id,user_id,state) VALUES (?,?,'PENDING')",space,user);
        }else{
            var row=rows.get(0);
            String state=row.get("state").toString(),v=row.get("verification").toString(),note=(String)row.get("evidence");
            boolean joined="JOINED".equals(state);
            switch(c.action){
                case "APPLY" -> {require(Set.of("LEFT","REJECTED").contains(state));state="PENDING";}
                case "ALLOW","DENY","WITHDRAW" -> {require("PENDING".equals(state));state=c.action.equals("ALLOW")?"JOINED":c.action.equals("DENY")?"REJECTED":"LEFT";}
                case "EXIT" -> {require(joined);state="LEFT";v="NONE";note=null;}
                case "PROVE" -> {
                    require(joined&&Set.of("NONE","REJECTED").contains(v)&&c.evidence!=null&&c.evidence.matches("[A-Za-z0-9_-]{4,32}"));
                    note=c.evidence;v="PENDING";
                }
                case "VERIFY","DECLINE" -> {require(joined&&"PENDING".equals(v));v=c.action.equals("VERIFY")?"APPROVED":"REJECTED";note=null;}
                case "REVOKE" -> {require(joined);v="NONE";note=null;}
                case "PREFER" -> {require(joined);db.update("UPDATE space_members SET preferred=0 WHERE user_id=? AND preferred AND space_id<>?",user,space);}
                default -> throw new ApiException(ErrorCode.VALIDATION_ERROR);
            }
            require(db.update("UPDATE space_members SET state=?,verification=?,evidence=?,preferred=IF(?='JOINED',preferred OR ?,0),revision=revision+1 WHERE space_id=? AND user_id=? AND revision=?",
                state,v,note,state,c.action.equals("PREFER"),space,user,c.revision)==1);
        }
        audit(a.id(),space,c.action);
        return ok(Map.of("revision",c.revision+1));
    }

    public record Spot(Long id,int revision,long spaceId,@NotBlank @Size(max=80) String name,@NotBlank @Size(max=120) String location,
         @NotNull LocalTime opens,@NotNull LocalTime closes,@NotNull @Size(max=160) String accessibility,boolean active,Instant closedUntil){}
    @GetMapping("/spots")
    public ApiResponse<Object> spots(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") long space,
       @RequestParam(defaultValue="0") int page){
        return ok(db.queryForList("""
          SELECT b.*,s.name AS community FROM public_spots b JOIN local_spaces s ON s.id=b.space_id
          WHERE (? OR (b.active AND s.active)) AND (?=0 OR b.space_id=?) ORDER BY b.id LIMIT 21 OFFSET ?
          """,a!=null&&a.roles().contains("ADMIN"),space,space,offset(page)));
    }
    @PostMapping("/spots") @PreAuthorize("hasRole('ADMIN')") @Transactional
    public ApiResponse<Object> spot(@AuthenticationPrincipal AuthenticatedUser a,@RequestBody @Valid Spot b){
        require(b.opens.isBefore(b.closes));
        long id=b.id==null?ids.nextId():b.id;
        var closed=b.closedUntil==null?null:LocalDateTime.ofInstant(b.closedUntil,ZoneOffset.UTC);
        require(!db.queryForList("SELECT id FROM local_spaces WHERE id=? AND active FOR SHARE",b.spaceId).isEmpty());
        if(b.id==null)db.update("INSERT INTO public_spots(id,space_id,name,location,opens,closes,accessibility,active,closed_until) VALUES (?,?,?,?,?,?,?,?,?)",
            id,b.spaceId,b.name,b.location,b.opens,b.closes,b.accessibility,b.active,closed);
        else {
            require(db.update("UPDATE public_spots SET name=?,location=?,opens=?,closes=?,accessibility=?,active=?,closed_until=?,revision=revision+1 WHERE id=? AND space_id=? AND revision=?",
                b.name,b.location,b.opens,b.closes,b.accessibility,b.active,closed,id,b.spaceId,b.revision)==1);
            alert("b.id",id,b.revision);
        }
        audit(a.id(),id,"SPOT_SAVE");
        return ok(Map.of("id",id));
    }
    private void alert(String field,long id,int revision){
        db.queryForList("""
          SELECT r.id,r.buyer_id,r.seller_id FROM reservations r JOIN trade_arrangements a ON r.id=a.reservation_id
          JOIN public_spots b ON b.id=a.spot_id WHERE a.status='CONFIRMED' AND r.status IN ('ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW') AND
          """+field+"=?",id).forEach(r->{
            long root=((Number)r.get("id")).longValue();
            for(String side:List.of("buyer_id","seller_id"))
                notices.publish(((Number)r.get(side)).longValue(),root,"SPOT_CHANGED","请复核交接安排","公共点信息有变动，请与对方协商。","spot:"+id+":"+revision+":"+root+":"+side);
        });
    }
    @GetMapping("/nearby")
    public ApiResponse<Object> nearby(@RequestParam(required=false) Double lat,@RequestParam(required=false) Double lng,
        @RequestParam(defaultValue="5") int radius,@RequestParam(defaultValue="0") long space,
        @RequestParam(defaultValue="false") boolean unknown,@RequestParam(defaultValue="false") boolean gift,
        @RequestParam(defaultValue="false") boolean graduation,@RequestParam(defaultValue="0") long category,
        @RequestParam(defaultValue="0") long preferred,@RequestParam(defaultValue="0") int page){
        require((lat==null)==(lng==null)&&Set.of(1,3,5,10).contains(radius));
        var args=new ArrayList<Object>();
        boolean located=lat!=null&&!unknown;
        String distance="NULL ";
        if(located){
            require(Math.abs(lat)<=90&&Math.abs(lng)<=180);
            distance="ST_Distance_Sphere(POINT(?,?),POINT(IF(l.lng=-180,180,l.lng),l.lat),6371008.8)";
            args.add(lng==-180?180:lng);args.add(lat);
        }
        String sql="SELECT p.id,p.title,p.price,p.intent_type,l.id AS space_id,l.name,l.lat,l.lng,"+distance+"""
             AS meters FROM products p JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id
             LEFT JOIN local_spaces l ON p.space_id=l.id AND l.active WHERE
             """+ProductVisibilityPolicy.visible()+" AND l.id IS "+(unknown?"NULL":"NOT NULL");
        if(space>0){sql+=" AND l.id=?";args.add(space);}
        if(category>0){sql+=" AND c.id=?";args.add(category);}
        if(gift)sql+=" AND p.intent_type='GIFT' AND p.price=0";
        if(graduation)sql+=" AND p.graduation_until>UTC_TIMESTAMP(3)";
        if(located){
            double delta=radius/110.0;
            sql+=" AND l.lat BETWEEN ? AND ? HAVING meters<=?";
            args.add(lat-delta);args.add(lat+delta);args.add(radius*1000);
        }
        sql+=" ORDER BY (l.id=?) DESC,meters,p.published_at DESC,p.id DESC LIMIT 21 OFFSET ?";
        args.add(preferred);args.add(offset(page));
        return ok(db.queryForList(sql,args.toArray()));
    }
}
