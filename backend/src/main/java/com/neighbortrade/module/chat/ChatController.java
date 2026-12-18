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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import static com.neighbortrade.common.api.ApiResponse.success;

@RestController
@RequestMapping("/api/chat")
@PreAuthorize("hasRole('USER')")
public class ChatController {
    final ChatStore store;
    final ChatMessages messages;
    final ChatSocket sockets;
    public ChatController(ChatStore store,ChatMessages messages,ChatSocket sockets){
        this.store=store;this.messages=messages;this.sockets=sockets;
    }
    @PostMapping("/ticket")
    public ApiResponse<String> ticket(@AuthenticationPrincipal AuthenticatedUser a,jakarta.servlet.http.HttpServletRequest req){
        return success(sockets.issue(a,req.getHeader("Authorization")));
    }
    @GetMapping("/settings")
    public ApiResponse<ChatStore.Preferences> settings(@AuthenticationPrincipal AuthenticatedUser a){return success(store.settings(a.id()));}
    @PutMapping("/settings")
    public ApiResponse<Void> save(@AuthenticationPrincipal AuthenticatedUser a,@RequestBody ChatStore.Preferences p){
        store.save(a.id(),p);return success(null);
    }
    @GetMapping("/blocks")
    public ApiResponse<List<Map<String,Object>>> blocks(@AuthenticationPrincipal AuthenticatedUser a){
        return success(store.rows("SELECT peer AS peerId,since FROM chat_blocks WHERE owner=? ORDER BY since DESC",a.id()));
    }
    @PutMapping("/blocks/{peer}")
    public ApiResponse<Void> block(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long peer,@RequestParam boolean on){
        store.block(a.id(),peer,on);return success(null);
    }
    @GetMapping("/unread")
    public ApiResponse<Map<String,Long>> unread(@AuthenticationPrincipal AuthenticatedUser a){
        var result=new LinkedHashMap<String,Long>();
        result.put("chat",messages.unread(a.id()));
        store.db().query("SELECT "+com.neighbortrade.module.notification.repository.NotificationRepository.GROUP_SQL+"""
            k,COUNT(*) n FROM notifications
            WHERE recipient_id=? AND delivery_status='SENT' AND read_at IS NULL GROUP BY k
            """,rs->{result.put(rs.getString(1),rs.getLong(2));},a.id());
        return success(result);
    }
    @GetMapping("/inbox")
    public ApiResponse<List<Map<String,Object>>> inbox(@AuthenticationPrincipal AuthenticatedUser a,
            @RequestParam(defaultValue="")String q,@RequestParam(defaultValue="false")boolean unread,
            @RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="false")boolean hidden){
        return success(messages.inbox(a.id(),q,unread,page,hidden));
    }
    @GetMapping("/peers/{peer}")
    public ApiResponse<Map<String,Object>> state(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long peer){
        return success(messages.state(a.id(),peer));
    }
    @PutMapping("/peers/{peer}")
    public ApiResponse<Void> flags(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long peer,@RequestParam String flag,@RequestParam boolean on){
        store.flags(a.id(),peer,flag,on);return success(null);
    }
    @PutMapping("/receipts")
    public ApiResponse<Void> mark(@AuthenticationPrincipal AuthenticatedUser a,@RequestBody List<ChatStore.Cursor> cursors){
        store.mark(a.id(),cursors);return success(null);
    }
    @PostMapping("/read-all")
    public ApiResponse<Void> markAll(@AuthenticationPrincipal AuthenticatedUser a){
        var snapshot=store.db().query("""
            SELECT IF(t.a=h.user_id,t.b,t.a),t.last_seq FROM chat_members h JOIN chat_threads t ON h.thread_id=t.id
            WHERE h.user_id=? AND h.read_seq<t.last_seq
            """,(rs,n)->new ChatStore.Cursor(rs.getLong(1),rs.getLong(2),true),a.id());
        for(int i=0;i<snapshot.size();i+=100)store.mark(a.id(),snapshot.subList(i,Math.min(i+100,snapshot.size())));
        return success(null);
    }
    @GetMapping("/peers/{peer}/messages")
    public ApiResponse<List<Map<String,Object>>> history(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long peer,
            @RequestParam(defaultValue="9223372036854775807")long before,@RequestParam(defaultValue="0")long after){
        return success(messages.messages(a.id(),peer,before,after));
    }
    @PostMapping("/peers/{peer}/messages")
    public ApiResponse<Map<String,Object>> send(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long peer,@RequestBody ChatMessages.Draft draft){
        return success(messages.send(a,peer,draft,null));
    }
    @PostMapping(value="/peers/{peer}/images",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String,Object>> upload(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long peer,
            @RequestParam String request,@RequestParam(required=false)Long productId,@RequestParam(required=false)Long tradeId,
            @RequestParam(required=false)Long quote,@RequestPart MultipartFile file){
        store.access().requireCapability(a,"COMMUNICATION");
        ChatStore.allow(store.permitted(a.id(),peer,true));
        return success(messages.send(a,peer,new ChatMessages.Draft(request,null,productId,tradeId,quote,false),messages.prepare(file)));
    }
    @GetMapping("/images/{id}")
    public ResponseEntity<byte[]> image(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@RequestParam(defaultValue="true")boolean small){
        return picture(messages.file(a.id(),id,small));
    }
    static ResponseEntity<byte[]> picture(byte[] data){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff")
            .contentType(data[0]==(byte)0x89?MediaType.IMAGE_PNG:MediaType.IMAGE_JPEG).body(data);
    }
    @PutMapping("/peers/{peer}/recall/{seq}")
    public ApiResponse<Void> recall(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long peer,@PathVariable long seq){
        messages.recall(a.id(),peer,seq);return success(null);
    }
    @GetMapping("/search")
    public ApiResponse<List<Map<String,Object>>> search(@AuthenticationPrincipal AuthenticatedUser a,
            @RequestParam(required=false) Long peer,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String kind,
            @RequestParam(required=false)LocalDate from,@RequestParam(required=false)LocalDate to,@RequestParam(defaultValue="0") int page){
        return success(messages.search(a.id(),peer,q,kind,from,to,page));
    }
}
