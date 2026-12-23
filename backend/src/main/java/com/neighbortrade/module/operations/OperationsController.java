package com.neighbortrade.module.operations;

import com.fasterxml.jackson.databind.JsonNode;
import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.assistant.ListingAdvisor;
import com.neighbortrade.module.chat.ChatSocket;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.neighbortrade.module.operations.OperationsService.*;

@RestController
@RequestMapping("/api/ops")
public class OperationsController {
    private final OperationsService service;
    private final OperationsMetrics metrics;
    private final OperationsExport exports;
    private final ChatSocket socket;
    private final ListingAdvisor advisor;
    private final ObjectProvider<MeterRegistry> meters;
    public OperationsController(OperationsService service,OperationsMetrics metrics,OperationsExport exports,
                                 ChatSocket socket,ListingAdvisor advisor,ObjectProvider<MeterRegistry> meters){
        this.service=service;this.metrics=metrics;this.exports=exports;this.socket=socket;this.advisor=advisor;this.meters=meters;
    }
    @GetMapping("/feed")
    public ApiResponse<List<Map<String,Object>>> feed(@AuthenticationPrincipal AuthenticatedUser u,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="ALL") String kind){
        return ApiResponse.success(service.feed(u,page,kind));
    }
    @GetMapping("/contents")
    public ApiResponse<List<Map<String,Object>>> contents(@AuthenticationPrincipal AuthenticatedUser u,@RequestParam(defaultValue="0") int page){
        return ApiResponse.success(service.contentList(u,page));
    }
    @GetMapping("/categories")
    public ApiResponse<Map<String,Object>> categories(@AuthenticationPrincipal AuthenticatedUser u,@RequestParam(defaultValue="0") long id){
        return ApiResponse.success(service.categories(u,id));
    }
    @GetMapping("/reports")
    public ApiResponse<List<Map<String,Object>>> reports(@AuthenticationPrincipal AuthenticatedUser u,
            @RequestParam(defaultValue="false") boolean desk,@RequestParam(defaultValue="0") int page){
        return ApiResponse.success(service.reports(u,desk,page));
    }
    @PostMapping("/commands")
    public ApiResponse<String> command(@AuthenticationPrincipal AuthenticatedUser u,@RequestBody JsonNode body){
        return ApiResponse.success(String.valueOf(service.execute(u,body)));
    }
    @GetMapping("/queue")
    public ApiResponse<Map<String,Object>> queue(@AuthenticationPrincipal AuthenticatedUser u){
        access(u,"ADMIN","AUDITOR");
        return ApiResponse.success(service.queue(u));
    }
    @GetMapping("/health")
    public ApiResponse<Map<String,Object>> health(@AuthenticationPrincipal AuthenticatedUser u){
        ops(u);
        var stats=service.health();
        stats.put("socket",socket.connectionCount());
        stats.put("ai",advisor.runtimeCounts());
        var registry=meters.getIfAvailable();
        if(registry!=null){
            long calls=0;double duration=0;
            for(var timer:registry.find("http.server.requests").timers()){
                calls+=timer.count();duration+=timer.totalTime(TimeUnit.MILLISECONDS);
            }
            stats.put("requests",calls);
            if(calls>0)stats.put("averageMs",Math.round(duration/calls));
        }
        return ApiResponse.success(stats);
    }
    @GetMapping("/board")
    public ApiResponse<OperationsMetrics.Board> board(@AuthenticationPrincipal AuthenticatedUser u,@ModelAttribute OperationsMetrics.Filter filter){
        return ApiResponse.success(metrics.board(u,filter));
    }
    @PostMapping("/exports")
    public ApiResponse<String> create(@AuthenticationPrincipal AuthenticatedUser u,@RequestBody OperationsMetrics.Filter filter,
            @RequestParam String format,@RequestParam UUID request){
        return ApiResponse.success(exports.create(u,filter,format,request));
    }
    @GetMapping("/exports/{ticket}")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal AuthenticatedUser u,@PathVariable UUID ticket){
        return exports.download(u,ticket);
    }
}
