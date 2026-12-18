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
import org.springframework.http.ResponseEntity;
import static com.neighbortrade.common.api.ApiResponse.success;

@RestController
@RequestMapping("/api/chat")
@PreAuthorize("hasRole('USER')")
public class ChatSafetyController {
    private final ChatSafety safety;
    public ChatSafetyController(ChatSafety safety){this.safety=safety;}
    @PostMapping("/reports")
    public ApiResponse<Long> report(@AuthenticationPrincipal AuthenticatedUser a,@RequestBody ChatSafety.Selection selection){
        return success(safety.report(a,selection));
    }
    @GetMapping("/reports")
    public ApiResponse<List<Map<String,Object>>> mine(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page){
        return success(safety.list(a,false,"","",page));
    }
    public record AdditionalNote(String note){}
    @PostMapping("/reports/{id}/note")
    public ApiResponse<Void> supplement(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@RequestBody AdditionalNote note){
        safety.supplement(a,id,note.note());return success(null);
    }
    @GetMapping("/admin/reports") @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<Map<String,Object>>> queue(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page,
        @RequestParam(defaultValue="")String category,@RequestParam(defaultValue="")String state){
        return success(safety.list(a,true,state,category,page));
    }
    @PutMapping("/admin/reports/{id}") @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> process(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@RequestBody ChatSafety.Resolution action){
        safety.process(a,id,action);return success(null);
    }
    @GetMapping("/cases/{id}")
    public ApiResponse<Map<String,Object>> candidates(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,
        @RequestParam(defaultValue="")String q,@RequestParam(required=false)LocalDate day,@RequestParam(defaultValue="9223372036854775807")long before){
        return success(safety.candidates(a,id,q,day,before));
    }
    @PostMapping("/cases/{id}")
    public ApiResponse<Long> submit(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@RequestBody ChatSafety.Selection selection){
        return success(safety.submit(a,id,selection));
    }
    @GetMapping("/records") @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ApiResponse<Map<String,Object>> records(@AuthenticationPrincipal AuthenticatedUser a,
            @RequestParam(required=false)Long report,@RequestParam(required=false)Long evidence){
        return success(safety.view(a,report,evidence));
    }
    @GetMapping("/records/{id}/image") @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<byte[]> image(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id){
        return ChatController.picture(safety.picture(a,id));
    }
}
