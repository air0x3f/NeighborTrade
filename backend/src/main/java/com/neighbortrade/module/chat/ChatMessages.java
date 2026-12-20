package com.neighbortrade.module.chat;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import static com.neighbortrade.module.chat.ChatStore.*;
import static com.neighbortrade.module.product.domain.ProductVisibilityPolicy.PUBLIC_VISIBILITY_SQL;
import com.neighbortrade.module.product.service.ImageValidationService;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ChatMessages {
    private final ChatStore s;
    private final ImageValidationService images;
    public ChatMessages(ChatStore s,ImageValidationService images){this.s=s;this.images=images;}
    public record Draft(String request,String body,Long productId,Long tradeId,Long quote,boolean card){}
    record Media(byte[] full,byte[] thumb){}
    private final java.util.concurrent.Semaphore decoders=new java.util.concurrent.Semaphore(2);

    // No detached upload handles. Re-encode before acquiring conversation locks.
    Media prepare(MultipartFile file) {
        require(!file.isEmpty() && file.getSize()<=4*1024*1024);
        limit(decoders.tryAcquire());
        try{
            var v=images.validate(file.getBytes());
            require(v.size()<=8*1024*1024);
            BufferedImage src=ImageIO.read(new ByteArrayInputStream(v.bytes()));
            double scale=Math.min(1,320d/Math.max(src.getWidth(),src.getHeight()));
            BufferedImage thumb=new BufferedImage(Math.max(1,(int)(scale*src.getWidth())),Math.max(1,(int)(scale*src.getHeight())),BufferedImage.TYPE_INT_RGB);
            var g=thumb.createGraphics();
            try{g.drawImage(src,0,0,thumb.getWidth(),thumb.getHeight(),null);}finally{g.dispose();}
            var buf=new ByteArrayOutputStream();ImageIO.write(thumb,"jpeg",buf);
            return new Media(v.bytes(),buf.toByteArray());
        }catch(IOException e){throw new ApiException(ErrorCode.VALIDATION_ERROR);}
        finally{decoders.release();}
    }
    static final String PRODUCT_FROM=" FROM products p JOIN users s ON s.id=p.seller_id JOIN categories c ON p.category_id=c.id WHERE "+PUBLIC_VISIBILITY_SQL;
    Map<String,Object> product(long id){
        return s.one("""
            SELECT p.id,p.title,p.price,p.intent_type AS intent,p.condition_code AS quality,p.location_text AS area,
            p.seller_id AS sellerId,(SELECT i.id FROM product_images i WHERE i.product_id=p.id ORDER BY is_cover DESC,sort_order,id LIMIT 1) AS coverId
            """+PRODUCT_FROM+" AND p.id=?",id);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> send(AuthenticatedUser actor,long peer,Draft d,Media media){
        long me=actor.id();
        require(d.request!=null && d.request.matches("[a-zA-Z0-9_-]{8,50}"));
        String key=me+"-"+d.request;
        String kind=media!=null?"IMAGE":d.card?"PRODUCT":"TEXT";
        String body=kind.equals("TEXT")?text(d.body,2000):null;
        require(!d.card || d.productId!=null);
        String hash=s.hash(List.of(d,kind,media==null?"":sha(media.full)));
        if(d.productId!=null)s.one("SELECT id FROM products WHERE id=? FOR SHARE",d.productId);
        if(d.tradeId!=null)s.one("SELECT id FROM reservations WHERE id=? FOR SHARE",d.tradeId);
        s.pair(me,peer);
        s.access().requireCapability(actor,"COMMUNICATION");
        Long old=s.thread(me,peer,true);
        if(old!=null){
            var found=s.rows("SELECT id,seq,fingerprint FROM chat_messages WHERE thread_id=? AND client_key=?",old,key);
            if(!found.isEmpty()){
                var m=found.get(0);
                if(!m.get("fingerprint").equals(hash))throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);
                return Map.of("id",m.get("id"),"seq",m.get("seq"));
            }
        }
        allow(s.permitted(me,peer,media!=null));
        limit(s.count("SELECT COUNT(*) FROM chat_messages WHERE author=? AND sent>UTC_TIMESTAMP(3)-INTERVAL 1 SECOND",me)<15);
        if(old==null)limit(s.count("""
            SELECT COUNT(*) FROM chat_messages WHERE author=? AND seq=1 AND sent>UTC_TIMESTAMP(3)-INTERVAL 1 HOUR
            """,me)<25);
        if(d.tradeId!=null){
            var trade=s.one("SELECT product_id FROM reservations WHERE id=? AND "+PARTIES,d.tradeId,me,peer,me,peer);
            require(d.productId==null || d.productId==num(trade,"product_id"));
        }
        String snapshot=d.productId==null?null:s.encode(product(d.productId));
        long thread=old==null?s.ensure(me,peer):old;
        if(d.quote!=null)require(s.count("SELECT COUNT(*) FROM chat_messages WHERE thread_id=? AND seq=? AND recalled IS NULL AND author IS NOT NULL",thread,d.quote)==1);
        if(body!=null)limit(s.count("""
            SELECT COUNT(*) FROM chat_messages WHERE thread_id=? AND author=? AND sent>UTC_TIMESTAMP(3)-INTERVAL 30 SECOND AND body=?
            """,thread,me,body)<3);
        if(!s.follows(peer,me) && s.count("SELECT EXISTS(SELECT 1 FROM reservations WHERE "+PARTIES+" AND accepted_at IS NOT NULL)",me,peer,me,peer)==0){
            limit(s.count("""
                SELECT COUNT(*) FROM chat_messages WHERE thread_id=? AND author=? AND sent>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
                AND seq>COALESCE((SELECT MAX(seq) FROM chat_messages WHERE thread_id=? AND author=?),0)
                """,thread,me,thread,peer)<8);
        }
        long seq=advance(thread,true);
        long id=s.next();
        s.db().update("""
            INSERT INTO chat_messages(id,thread_id,seq,author,client_key,fingerprint,kind,body,quote_seq,product_id,trade_id,card)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
            """,id,thread,seq,me,key,hash,kind,body,d.quote,d.productId,d.tradeId,snapshot);
        if(media!=null)s.db().update("INSERT INTO chat_media VALUES(?,?,?,?)",id,media.thumb,media.full,sha(media.full));
        s.emit(me,"CONVERSATION_UPDATED",thread,seq);
        s.emit(peer,"MESSAGE_CREATED",thread,seq);
        return Map.of("id",id,"seq",seq);
    }
    long advance(long thread,boolean ordinary){
        s.db().update("UPDATE chat_threads SET last_seq=last_seq+1,bumped=UTC_TIMESTAMP(3) WHERE id=?",thread);
        if(ordinary)s.db().update("UPDATE chat_members SET hidden=0 WHERE thread_id=? AND hidden",thread);
        return s.count("SELECT last_seq FROM chat_threads WHERE id=?",thread);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void recall(long me,long peer,long seq){
        s.pair(me,peer);
        Long thread=s.thread(me,peer,true);allow(thread!=null);
        var m=s.one("SELECT id,author,recalled FROM chat_messages WHERE thread_id=? AND seq=? FOR UPDATE",thread,seq);
        allow(m.get("author")!=null && num(m,"author")==me);
        if(m.get("recalled")!=null)return;
        conflict(s.db().update("""
            UPDATE chat_messages SET recalled=UTC_TIMESTAMP(3) WHERE thread_id=? AND seq=? AND sent>UTC_TIMESTAMP(3)-INTERVAL 2 MINUTE
            """,thread,seq)==1);
        // freeze() and recall() serialize on the same thread. Never drop a protected original.
        s.db().update("""
            DELETE FROM chat_media WHERE message_id=? AND NOT EXISTS(
              SELECT 1 FROM chat_records WHERE message_id=?)
            """,m.get("id"),m.get("id"));
        s.both(me,peer,"MESSAGE_RECALLED",thread,seq);
    }
    static final String UNREAD="""
        (SELECT COUNT(*) FROM chat_messages u WHERE u.thread_id=h.thread_id
        AND u.seq>h.read_seq AND u.author<>h.user_id AND u.recalled IS NULL)
        """;
    Map<String,Long> summary(long user){
        var result=new LinkedHashMap<String,Long>();
        result.put("chat",unread(user));
        s.db().query("SELECT "+com.neighbortrade.module.notification.repository.NotificationRepository.GROUP_SQL+"""
            k,COUNT(*) n FROM notifications
            WHERE recipient_id=? AND delivery_status='SENT' AND read_at IS NULL GROUP BY k
            """,rs->{result.put(rs.getString(1),rs.getLong(2));},user);
        return result;
    }
    long unread(long me){
        return s.count("SELECT COALESCE(SUM("+UNREAD+"),0) FROM chat_members h WHERE user_id=? AND NOT hidden",me);
    }
    static final String SUMMARY="""
        CASE WHEN m.recalled IS NOT NULL THEN '消息已撤回' WHEN m.kind='IMAGE' THEN '[图片]'
        WHEN m.kind='PRODUCT' THEN '[商品]' WHEN m.kind='SYSTEM' THEN '[交易]'
        ELSE CONCAT(IF(m.quote_seq IS NULL,'','[引用] '),LEFT(m.body,64)) END
        """;
    List<Map<String,Object>> inbox(long me,String q,boolean unread,int page,boolean hidden){
        require(page>=0 && page<=10000 && q.length()<=60);
        return s.rows("""
            SELECT t.id,t.last_seq AS latest,t.bumped,h.read_seq AS seen,h.pinned+0 AS pinned,h.muted+0 AS muted,
            u.display_name AS name,u.id AS peerId,p.id AS productId,
            (SELECT i.id FROM product_images i WHERE i.product_id=p.id ORDER BY i.is_cover DESC,i.sort_order,i.id LIMIT 1) AS coverId,
            """+UNREAD+" AS unread,IF(COALESCE(pref.preview,0),"+SUMMARY+",'私聊消息') AS summary "+"""
            FROM chat_members h JOIN chat_threads t ON h.thread_id=t.id
            JOIN users u ON u.id=IF(t.a=h.user_id,t.b,t.a)
            JOIN chat_messages m ON m.thread_id=t.id AND m.seq=t.last_seq
            LEFT JOIN chat_settings pref ON pref.user_id=h.user_id
            LEFT JOIN (products p JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id)
            ON p.id=m.product_id AND m.recalled IS NULL AND COALESCE(pref.preview,0)=1 AND
            """+PUBLIC_VISIBILITY_SQL+"""

            WHERE h.user_id=? AND h.hidden=? AND LOCATE(?,u.display_name)>0
            HAVING unread>=? ORDER BY pinned DESC,t.bumped DESC,t.id DESC LIMIT 40 OFFSET ?
            """,me,hidden,q,unread?1:0,page*40);
    }
    static final String SELECT="""
        SELECT m.id,m.thread_id AS threadId,m.seq,m.author AS authorId,m.kind,m.sent,m.recalled,
        m.deal_id AS dealId,m.deal_turn AS dealTurn,m.demand_id AS demandId,
        o.note AS offerNote,(SELECT COUNT(*) FROM negotiation_items ni WHERE ni.deal_id=m.deal_id) AS offerItems,
        o.amount AS offerAmount,o.state AS offerState,o.author AS offerAuthor,o.expires AS offerExpires,
        d.original AS offerOriginal,d.revision AS dealRevision,d.trade_id AS dealTrade,
        (SELECT title FROM negotiation_items ni WHERE ni.deal_id=m.deal_id ORDER BY product_id LIMIT 1) AS offerTitle,
        IF(m.recalled IS NULL,m.body,NULL) AS body,IF(m.recalled IS NULL,m.quote_seq,NULL) AS quote,
        IF(m.recalled IS NULL,m.product_id,NULL) AS productId,IF(m.recalled IS NULL,m.trade_id,NULL) AS tradeId,
        IF(p.id IS NOT NULL,m.card,NULL) AS card,
        IF(m.recalled IS NULL,q.author,NULL) AS quotedById,
        CASE WHEN m.recalled IS NOT NULL OR q.id IS NULL THEN NULL WHEN q.recalled IS NOT NULL THEN '原消息已撤回'
        WHEN q.kind='IMAGE' THEN '[图片]' WHEN q.kind='PRODUCT' THEN '[商品]' ELSE LEFT(q.body,60) END AS quoted,
        p.price AS currentPrice,p.id AS liveId,p.negotiable AS negotiable,p.trade_version AS tradeVersion,
        IF(p.id IS NULL,NULL,(SELECT i.id FROM product_images i WHERE i.product_id=p.id ORDER BY i.is_cover DESC,i.sort_order,i.id LIMIT 1)) AS coverId,
        IF(p.id IS NULL,NULL,NOT EXISTS(SELECT 1 FROM reservations r WHERE r.active_product_id=p.id)) AS available
        FROM chat_messages m
        LEFT JOIN negotiations d ON d.id=m.deal_id
        LEFT JOIN offer_rounds o ON o.deal_id=m.deal_id AND o.turn=m.deal_turn
        LEFT JOIN chat_messages q ON q.thread_id=m.thread_id AND q.seq=m.quote_seq
        LEFT JOIN (products p JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id)
        ON p.id=m.product_id AND m.recalled IS NULL AND
        """+PUBLIC_VISIBILITY_SQL+" ";
    List<Map<String,Object>> messages(long me,long peer,long before,long after){
        Long thread=s.thread(me,peer,false);
        if(thread==null)return List.of();
        return s.rows(SELECT+" WHERE m.thread_id=? AND m.seq<? AND m.seq>? ORDER BY m.seq "+(after>0?"ASC":"DESC")+" LIMIT 40",thread,before,after);
    }
    Map<String,Object> state(long me,long peer){
        require(peer!=me);
        var state=s.one("SELECT display_name AS name FROM users WHERE id=?",peer);
        Long thread=s.thread(me,peer,false);
        if(thread!=null)state.putAll(s.one("""
            SELECT t.id,t.last_seq AS latest,h.read_seq AS seen,h.pinned+0 AS pinned,h.muted+0 AS muted,h.hidden+0 AS hidden,
            o.delivered,IF(COALESCE(p.receipts,1),o.read_seq,NULL) AS peerRead
            FROM chat_threads t JOIN chat_members h ON h.thread_id=t.id JOIN chat_members o ON o.thread_id=t.id
            LEFT JOIN chat_settings p ON p.user_id=o.user_id WHERE t.id=? AND h.user_id=? AND o.user_id=?
            """,thread,me,peer));
        state.put("blocked",s.count("SELECT COUNT(*) FROM chat_blocks WHERE owner=? AND peer=?",me,peer)>0);
        boolean can=s.can(me,peer,false);
        state.put("canSend",can);state.put("canImage",can && s.permitted(me,peer,true));
        state.put("trades",s.rows("SELECT id,status,product_id AS productId FROM reservations WHERE "+PARTIES+" ORDER BY id DESC LIMIT 30",me,peer,me,peer));
        return state;
    }
    List<Map<String,Object>> search(long me,Long peer,String q,String kind,LocalDate from,LocalDate to,int page){
        require(page>=0 && page<=1000 && q.length()<=100 && Set.of("","TEXT","PRODUCT","IMAGE","SYSTEM").contains(kind));
        return s.rows("""
            SELECT m.id, m.seq,m.kind,m.sent,IF(t.a=h.user_id,t.b,t.a) AS peerId,
            IF(m.kind='TEXT',m.body,IF(m.kind='PRODUCT',IF(p.id IS NULL,NULL,JSON_UNQUOTE(JSON_EXTRACT(m.card,'$.title'))),m.body)) AS body
            FROM chat_members h JOIN chat_threads t ON t.id=h.thread_id JOIN chat_messages m ON m.thread_id=t.id
            LEFT JOIN (products p JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id)
            ON p.id=m.product_id AND
            """+PUBLIC_VISIBILITY_SQL+"""

            WHERE h.user_id=? AND m.recalled IS NULL AND (?='' OR m.kind=?) AND (?='' OR LOCATE(?,m.body)>0
            OR (p.id IS NOT NULL AND LOCATE(?,JSON_UNQUOTE(JSON_EXTRACT(m.card,'$.title')))>0)) AND m.sent>=? AND m.sent<?
            HAVING (? IS NULL OR peerId=?) ORDER BY m.sent DESC,m.id DESC LIMIT 30 OFFSET ?
            """,me,kind,kind,q,q,q,from==null?LocalDate.of(2000,1,1):from,to==null?LocalDate.of(2100,1,1):to.plusDays(1),peer,peer,page*30);
    }
    byte[] file(long me,long id,boolean small){
        return (byte[])s.one("SELECT "+(small?"b.thumb":"b.original")+" AS bytes FROM chat_media b JOIN chat_messages m ON m.id=b.message_id JOIN chat_members h ON h.thread_id=m.thread_id WHERE m.id=? AND h.user_id=? AND m.recalled IS NULL",id,me).get("bytes");
    }
}
