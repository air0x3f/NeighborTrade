package com.neighbortrade.module.reservation.service;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.contract.ReservationGroupPort;
import com.neighbortrade.common.contract.MeetVerified;
import org.springframework.context.ApplicationEventPublisher;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.reservation.repository.ExchangeRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static com.neighbortrade.module.reservation.repository.ExchangeRepository.*;

@RestController
@RequestMapping("/api/my/meet/{root}")
@PreAuthorize("hasRole('USER')")
public class MeetController {
    private final ExchangeRepository db;
    private final ReservationGroupPort groups;
    private final HandoverService trades;
    private final NotificationOutboxService notices;
    private final ApplicationEventPublisher events;
    private final SecureRandom random=new SecureRandom();
    private final SecretKeySpec key;
    public MeetController(ExchangeRepository db,ReservationGroupPort groups,HandoverService trades,
            NotificationOutboxService notices,ApplicationEventPublisher events,@Value("${neighbortrade.jwt.secret}") String secret){
        this.db=db;this.groups=groups;this.trades=trades;this.notices=notices;this.events=events;
        key=new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256");
    }
    byte[] digest(String challenge,String code){
        try{
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(key);
            return mac.doFinal(("meet/v1/"+challenge+"/"+code).getBytes(StandardCharsets.UTF_8));
        }catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    static void check(boolean value){if(!value)throw new ApiException(ErrorCode.CONFLICT,"请核对交易、有效约定、时段和交接码");}
    public record Input(long arrangement,String action,String code,String challenge){}
    @GetMapping
    public ApiResponse<Object> status(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable long root){
        var trade=db.one("SELECT buyer_id,seller_id FROM reservations WHERE id=? AND ? IN (buyer_id,seller_id)",root,user.id());
        groups.requirePrimary(root);
        return ApiResponse.success(JsonProjection.view(Map.of("swap",swap(root),"buyer",id(trade,"buyer_id")==user.id(),
                "records",db.rows("SELECT arrangement_id,presenter,verifier,consumed FROM meet_proofs WHERE reservation_id=? AND consumed IS NOT NULL",root))));
    }
    boolean swap(long root){return !db.rows("SELECT id FROM exchange_proposals WHERE first_reservation_id=?",root).isEmpty();}
    @PostMapping
    @PreAuthorize("hasRole('USER') and @accountAccessService.requireCapability(#p0,'FULFILLMENT')")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ApiResponse<Object> act(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable long root,@RequestBody Input input){
        var trade=trades.lockTrade(root);
        groups.requirePrimary(root);
        long buyer=id(trade,"buyer_id"),seller=id(trade,"seller_id");
        boolean issuing="ISSUE".equals(input.action);
        if(user.id()!=buyer&&user.id()!=seller)throw new ApiException(ErrorCode.FORBIDDEN);
        long other=user.id()==buyer?seller:buyer;
        long presenter=issuing?user.id():other, verifier=issuing?other:user.id();
        check(presenter==buyer||swap(root));
        var rows=db.rows("SELECT * FROM meet_proofs WHERE reservation_id=? AND presenter=? FOR UPDATE",root,presenter);
        var old=rows.isEmpty()?null:rows.get(0);
        if(old!=null&&old.get("consumed")!=null){
            check("CONSUME".equals(input.action)&&id(old,"verifier")==user.id()&&input.arrangement==id(old,"arrangement_id")&&old.get("challenge").equals(input.challenge));
            return ApiResponse.success(Map.of("result","DONE","at",time(old,"consumed").toInstant(ZoneOffset.UTC)));
        }
        check("ACCEPTED".equals(trade.get("status")));
        var a=db.one("SELECT * FROM trade_arrangements WHERE reservation_id=? AND status='CONFIRMED' FOR UPDATE",root);
        check(id(a,"id")==input.arrangement&&"IN_PERSON".equals(a.get("trade_method"))&&a.get("handover_at")!=null);
        if(a.get("spot_id")!=null)check(!db.rows("""
            SELECT b.id FROM public_spots b JOIN local_spaces s ON b.space_id=s.id
            WHERE b.id=? AND b.active AND s.active AND (b.closed_until IS NULL OR b.closed_until<=UTC_TIMESTAMP(3)) FOR SHARE
            """,a.get("spot_id")).isEmpty());
        var start=time(a,"handover_at");
        var end=a.get("handover_end_at")==null?start.plusMinutes(30):time(a,"handover_end_at");
        var now=db.now();
        check(!now.isBefore(start.minusMinutes(15))&&now.isBefore(end));
        if(issuing){
            if(old!=null)check(!now.isBefore(time(old,"issued").plusSeconds(((Number)old.get("attempts")).intValue()>=5?300:5)));
            var expires=end.isBefore(now.plusMinutes(5))?end:now.plusMinutes(5);
            String challenge=UUID.randomUUID().toString(),code=String.format(Locale.ROOT,"%06d",random.nextInt(1000000));
            if(old==null)db.change("INSERT INTO meet_proofs(reservation_id,presenter,verifier,arrangement_id,challenge,digest,issued,expires) VALUES (?,?,?,?,?,?,?,?)",
                root,presenter,verifier,input.arrangement,challenge,digest(challenge,code),now,expires);
            else db.change("UPDATE meet_proofs SET arrangement_id=?,challenge=?,digest=?,issued=?,expires=?,attempts=0 WHERE reservation_id=? AND presenter=?",
                input.arrangement,challenge,digest(challenge,code),now,expires,root,presenter);
            return ApiResponse.success(Map.of("code",code,"challenge",challenge,"expires",expires.toInstant(ZoneOffset.UTC)));
        }
        check(old!=null&&("PREVIEW".equals(input.action)||"CONSUME".equals(input.action))&&id(old,"verifier")==user.id()
           &&id(old,"arrangement_id")==input.arrangement&&now.isBefore(time(old,"expires"))&&((Number)old.get("attempts")).intValue()<5);
        String challenge=(String)old.get("challenge");
        check(old.get("digest")!=null);
        if(input.challenge!=null&&!challenge.equals(input.challenge)||input.code==null||!input.code.matches("[0-9]{6}")||
                !MessageDigest.isEqual((byte[])old.get("digest"),digest(challenge,input.code))){
            db.change("UPDATE meet_proofs SET attempts=attempts+1 WHERE reservation_id=? AND presenter=?",root,presenter);
            return ApiResponse.success(Map.of("result","INVALID"));
        }
        if("PREVIEW".equals(input.action))return ApiResponse.success(Map.of("challenge",challenge,"version",a.get("version_no"),"result","READY"));
        check(challenge.equals(input.challenge));
        check(db.change("UPDATE meet_proofs SET consumed=?,digest=NULL WHERE challenge=? AND consumed IS NULL AND expires>UTC_TIMESTAMP(3)",now,challenge)==1);
        String event="meet:"+root+":"+presenter;
        for(long who:new long[]{buyer,seller})
            notices.publish(who,root,"MEET_VERIFIED","面交已核销","已记录一次交接，仍须双方确认完成。",event+":"+who);
        events.publishEvent(new MeetVerified(buyer,seller,root,UUID.nameUUIDFromBytes(event.getBytes(StandardCharsets.UTF_8)).toString()));
        return ApiResponse.success(Map.of("result","DONE","at",now.toInstant(ZoneOffset.UTC)));
    }
}
