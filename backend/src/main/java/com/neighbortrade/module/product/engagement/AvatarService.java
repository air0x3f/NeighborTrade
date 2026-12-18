package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;

import com.neighbortrade.module.product.service.ProductImageStorage;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.support.*;
import org.springframework.scheduling.annotation.Scheduled;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.*;
import static com.neighbortrade.module.product.engagement.Engagement.check;
import static com.neighbortrade.module.product.engagement.Community.instant;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class AvatarService {
    private final ProductImageStorage storage;
    private final JdbcTemplate db;
    private final CommunityService service;
    private final SnowflakeIdGenerator ids;
    private final NotificationOutboxService notices;

    public AvatarService(ProductImageStorage storage,JdbcTemplate db,CommunityService service,
            SnowflakeIdGenerator ids,NotificationOutboxService notices){
        this.storage=storage;this.db=db;this.service=service;this.ids=ids;this.notices=notices;
    }
    public record Version(long id,long userId,String state,String reason,Instant createdAt,Instant auditedAt){}
    private static BufferedImage decode(MultipartFile file){
        check(!file.isEmpty()&&file.getSize()<=4*1024*1024);
        String name=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);
        try(var input=new MemoryCacheImageInputStream(file.getInputStream())){
            var readers=ImageIO.getImageReaders(input);
            check(readers.hasNext());
            var reader=readers.next();
            try{
                String type=reader.getFormatName().toLowerCase(Locale.ROOT);
                check((("png".equals(type)&&name.endsWith(".png"))||("jpeg".equals(type)&&name.matches(".+\\.jpe?g")))
                    && ("image/"+type).equalsIgnoreCase(file.getContentType()));
                reader.setInput(input,true,true);
                int w=reader.getWidth(0),h=reader.getHeight(0);
                check(w>0&&h>0&&w<=4096&&h<=4096&&(long)w*h<=12000000);
                return reader.read(0);
            }finally{reader.dispose();}
        }catch(IOException|IllegalArgumentException ex){throw new ApiException(ErrorCode.VALIDATION_ERROR);}
    }
    private static byte[] scale(BufferedImage image,int size)throws IOException{
        var copy=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
        var g=copy.createGraphics();
        int side=Math.min(image.getWidth(),image.getHeight()),x=(image.getWidth()-side)/2,y=(image.getHeight()-side)/2;
        try{
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image,0,0,size,size,x,y,x+side,y+side,null);
        }finally{g.dispose();}
        var output=new ByteArrayOutputStream();
        ImageIO.write(copy,"png",output);
        return output.toByteArray();
    }
    private void store(String key,byte[] bytes)throws IOException{
        storage.store(key,bytes);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            public void afterCompletion(int status){
                if(status==STATUS_ROLLED_BACK)try{storage.delete(key);}
                catch(IOException ex){org.slf4j.LoggerFactory.getLogger(AvatarService.class).warn("Avatar rollback cleanup failed",ex);}
            }
        });
    }
    public Version upload(long me,MultipartFile file){
        if(file==null)throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var image=decode(file);
        service.lock(me);
        long id=ids.nextId();
        String key="avatars/"+UUID.randomUUID()+".png";
        try{store(key,scale(image,320));store(key+".thumb.png",scale(image,80));}
        catch(IOException ex){throw new ApiException(ErrorCode.INTERNAL_ERROR);}
        db.update("UPDATE avatar_versions SET state='REPLACED' WHERE user_id=? AND state='PENDING'",me);
        db.update("INSERT INTO avatar_versions(id,user_id,state,object_key) VALUES (?,?,'PENDING',?)",id,me,key);
        service.audit(me,"AVATAR_SUBMITTED",id,false);
        return list(me,0,1).content().get(0);
    }
    public void remove(long me){
        service.lock(me);
        if(db.update("UPDATE avatar_versions SET state='REMOVED' WHERE user_id=? AND state IN ('PENDING','APPROVED')",me)>0)
            service.audit(me,"AVATAR_REMOVED",me,false);
    }
    public PageResponse<Version> list(Long owner,int page,int size){
        Community.page(page,size);
        String where=owner==null?"state='PENDING'":"user_id="+owner;
        long total=db.queryForObject("SELECT COUNT(*) FROM avatar_versions WHERE "+where,Long.class);
        var rows=db.query("SELECT id,user_id,state,reason,created_at,audited_at FROM avatar_versions WHERE "+where
            +" ORDER BY id "+(owner==null?"ASC":"DESC")+" LIMIT ? OFFSET ?",
            (r,n)->new Version(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),instant(r,"created_at"),instant(r,"audited_at")),size,page*size);
        return PageResponse.of(rows,page,size,total);
    }
    public void audit(long actor,long id,boolean approve,String reason){
        check(approve||reason!=null&&!reason.isBlank()&&reason.length()<=300);
        if(!approve)Community.safe(reason);
        long owner=db.queryForList("SELECT user_id FROM avatar_versions WHERE id=?",Long.class,id).stream().findFirst()
            .orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
        check(actor!=owner);
        service.lock(owner);
        if(approve)db.update("UPDATE avatar_versions SET state='REPLACED' WHERE user_id=? AND state='APPROVED'",owner);
        check(db.update("""
            UPDATE avatar_versions SET state=?,reason=?,moderator_id=?,audited_at=UTC_TIMESTAMP(3)
            WHERE id=? AND state='PENDING'
            """,approve?"APPROVED":"REJECTED",approve?null:reason.strip(),actor,id)==1);
        service.audit(actor,approve?"AVATAR_APPROVED":"AVATAR_REJECTED",id,true);
        notices.publishBusiness("USER",owner,owner,"AVATAR_RESULT","头像审核结果",
                approve?"新头像已生效。":"未通过审核："+reason,"avatar:"+id);
    }
    public byte[] bytes(long owner,long id,boolean pending,boolean small){
        if(!pending)service.active(owner);
        var keys=db.queryForList("SELECT object_key FROM avatar_versions WHERE user_id=? AND id=? AND state=?",
                String.class,owner,id,pending?"PENDING":"APPROVED");
        return keys.stream().findFirst().flatMap(key->storage.load("LOCAL",null,key+(small?".thumb.png":"")))
            .orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND)).bytes();
    }
    @Scheduled(fixedDelay=300000,initialDelay=30000)
    public void clean(){
        for(var key:db.queryForList("""
            SELECT object_key FROM avatar_versions WHERE state IN ('REPLACED','REMOVED','REJECTED')
            AND cleaned_at IS NULL ORDER BY id LIMIT 40
            """,String.class)){
            try{
                storage.delete(key);storage.delete(key+".thumb.png");
                db.update("UPDATE avatar_versions SET cleaned_at=UTC_TIMESTAMP(3) WHERE object_key=?",key);
            }catch(IOException ex){org.slf4j.LoggerFactory.getLogger(AvatarService.class).warn("Avatar cleanup will retry",ex);}
        }
    }
}
