package com.neighbortrade.module.admin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.HexFormat;
import java.security.MessageDigest;

/** Bounded read-only official-source call. Network I/O occurs before the short audit transaction. */
@Service
public class CalendarSourceVerificationService {
    private final ObjectMapper json;private final JdbcTemplate jdbc;private final SnowflakeIdGenerator ids;
    private final TransactionTemplate audit;
    public CalendarSourceVerificationService(ObjectMapper json,JdbcTemplate jdbc,SnowflakeIdGenerator ids,PlatformTransactionManager manager) {
        this.json=json;this.jdbc=jdbc;this.ids=ids;audit=new TransactionTemplate(manager);audit.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public Verification verify(AuthenticatedUser actor,int year) {
        if(actor==null || !actor.roles().contains("ADMIN"))throw new ApiException(ErrorCode.FORBIDDEN);
        if(year!=2026 && year!=2027)throw new ApiException(ErrorCode.VALIDATION_ERROR,"Only bundled official calendar years can be verified");
        String url;String expected;
        try(var input=getClass().getResourceAsStream("/calendar/china-"+year+".json")) {
            var config=json.readTree(input);url=config.path("sourceUrl").asText();expected=config.path("sourcePageSha256").asText();
        } catch(java.io.IOException e) {throw new IllegalStateException("Verified calendar configuration missing",e);}
        URI uri=URI.create(url);
        if(!"https".equals(uri.getScheme()) || !("www.beijing.gov.cn".equals(uri.getHost()) || "www.forestry.gov.cn".equals(uri.getHost())) || uri.getPort()!=-1 || uri.getUserInfo()!=null)throw new IllegalStateException("Official-source allowlist mismatch");
        Verification result;
        try {
            HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
            HttpRequest request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).header("User-Agent","NeighborTrade-Course-CalendarVerification/0.1").GET().build();
            var pending=client.sendAsync(request,ignored->new BoundedBody());
            HttpResponse<byte[]> response;
            try { response=pending.get(8,java.util.concurrent.TimeUnit.SECONDS); }
            catch(java.util.concurrent.TimeoutException e) {pending.cancel(true);throw new java.io.IOException("Official source timed out",e);}
            catch(java.util.concurrent.ExecutionException e) {throw new java.io.IOException("Official source unavailable",e);}
            byte[] bytes=response.body();
            String sha=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            result=new Verification(year,url,response.statusCode(),response.statusCode()==200,response.statusCode()==200 && sha.equals(expected),sha,response.statusCode()==200?sha.equals(expected)?"MATCH":"PAGE_CHANGED_REVIEW_REQUIRED":"HTTP_FAILURE");
        } catch(InterruptedException e) {Thread.currentThread().interrupt();result=new Verification(year,url,0,false,false,null,"INTERRUPTED");}
        catch(java.io.IOException e) {result=new Verification(year,url,0,false,false,null,"NETWORK_UNAVAILABLE");}
        catch(java.security.NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
        Verification captured=result;
        audit.executeWithoutResult(status->jdbc.update("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES (?,'ADMIN',?,'CALENDAR_SOURCE_VERIFIED','SYSTEM',NULL,?)",
            ids.nextId(),actor.id(),"year="+year+"; httpStatus="+captured.httpStatus()+"; result="+captured.result()+"; pageSha256="+captured.pageSha256()));
        return result;
    }
    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final java.util.concurrent.CompletableFuture<byte[]> body=new java.util.concurrent.CompletableFuture<>();
        private final java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;
        public java.util.concurrent.CompletionStage<byte[]> getBody() { return body; }
        public void onSubscribe(java.util.concurrent.Flow.Subscription value) {subscription=value;subscription.request(1);}
        public void onNext(java.util.List<java.nio.ByteBuffer> items) {
            for(var item:items) {
                if(bytes.size()+item.remaining()>1024*1024) {subscription.cancel();body.completeExceptionally(new java.io.IOException("Official source exceeds 1 MiB"));return;}
                byte[] chunk=new byte[item.remaining()];item.get(chunk);bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) {body.completeExceptionally(error);}
        public void onComplete() {body.complete(bytes.toByteArray());}
    }
    public record Verification(int year,String sourceUrl,int httpStatus,boolean reachable,boolean matchesReviewedPage,String pageSha256,String result) { }
}
