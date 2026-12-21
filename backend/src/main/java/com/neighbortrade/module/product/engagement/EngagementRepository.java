package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.module.product.service.CategoryService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import static com.neighbortrade.module.product.engagement.Engagement.*;

@Repository
public class EngagementRepository {
    static final String FROM = " FROM products p JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id ";
    static String publicRows() {return "(" + ProductVisibilityPolicy.visible() + " AND p.category_id IN (:cats))";}
    static final String BUSY = "EXISTS(SELECT 1 FROM reservations r WHERE r.product_id=p.id AND r.status IN (:active))";
    static final String COVER = "CONCAT('/api/products/',p.id,'/images/',pi.id)";
    static final String IMAGES = " LEFT JOIN product_images pi ON pi.product_id=p.id AND pi.is_cover=1 ";
    private final NamedParameterJdbcTemplate db;
    private final CategoryService categories;

    public EngagementRepository(NamedParameterJdbcTemplate db, CategoryService categories) {
        this.db = db;
        this.categories = categories;
    }

    MapSqlParameterSource params() {
        var cats = categories.getPublicCategoryIds();
        return new MapSqlParameterSource("cats", cats.isEmpty() ? Set.of(-1L) : cats)
                .addValue("active", ReservationStatus.occupyingCodes());
    }

    void lock(long id) {
        check(id > 0);
        if (db.getJdbcTemplate().queryForList("SELECT id FROM products WHERE id=? FOR UPDATE",Long.class,id).isEmpty())
            throw new ApiException(ErrorCode.NOT_FOUND);
    }

    List<Counters> counters(long user, List<Long> products) {
        String sql = """
                SELECT p.id,p.seller_id,s.display_name,f.user_id IS NOT NULL,f.alert_since IS NOT NULL,
                    (SELECT COUNT(*) FROM product_favorites a WHERE a.product_id=p.id),
                    COALESCE((SELECT SUM(views) FROM product_activity_daily d WHERE d.product_id=p.id),0)
                """ + FROM + " LEFT JOIN product_favorites f ON f.product_id=p.id AND f.user_id=:uid"
                + " WHERE p.id IN (:ids) AND " + publicRows();
        return db.query(sql,params().addValue("uid",user).addValue("ids",ids(products)),
                (r,n) -> new Counters(r.getLong(1),r.getLong(2),r.getString(3),r.getBoolean(4),
                        r.getBoolean(5),r.getLong(6),r.getLong(7)));
    }

    Counters one(long user,long id) {
        return counters(user,List.of(id)).stream().findFirst().orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    PageResponse<Entry> feed(long user, boolean favorites, int page, int size, String intent, String state, String q) {
        check(page >= 0 && size >= 1 && size <= 50);
        String source = favorites ? "product_favorites" : "product_footprints";
        String time = favorites ? "created_at" : "viewed_at";
        var args = params().addValue("uid",user).addValue("limit",size).addValue("offset",(long)page*size);
        String status = "CASE WHEN p.listing_status='SOLD' THEN 'SOLD' WHEN p.listing_status='DELISTED' THEN 'DELISTED'"
                + " WHEN NOT " + publicRows() + " THEN 'INVALID' WHEN " + BUSY + " THEN 'RESERVED' ELSE 'FREE' END";
        String where = FROM + " JOIN " + source + " h ON h.product_id=p.id WHERE h.user_id=:uid ";
        if (intent != null) {
            check(Set.of("SALE","EXCHANGE","GIFT").contains(intent));
            where += " AND " + publicRows() + " AND p.intent_type=:intent";
            args.addValue("intent",intent);
        }
        if (state != null) {
            check(Set.of("FREE","RESERVED","DELISTED","SOLD","INVALID").contains(state));
            where += " AND (" + status + ")=:state";
            args.addValue("state",state);
        }
        if (q != null && !q.isBlank()) {
            where += " AND " + publicRows() + " AND LOCATE(:term,p.title)>0";
            args.addValue("term",keyword(q));
        }
        long total = db.queryForObject("SELECT COUNT(*)" + where,args,Long.class);
        // Page the private keys first. Do not select even the title or price of a hidden product.
        String sql = "WITH feed AS (SELECT p.id,h."+time+" saved,"+status+" state"+where+
                " ORDER BY saved DESC,p.id DESC LIMIT :limit OFFSET :offset) " + """
                SELECT h.id,h.state,h.saved,p.title,p.price,p.condition_code,p.intent_type,p.location_text,
                       %s,f.user_id IS NOT NULL,f.alert_since IS NOT NULL
                FROM feed h LEFT JOIN products p ON p.id=h.id AND h.state IN ('FREE','RESERVED')
                """.formatted(COVER) + IMAGES + """
                LEFT JOIN product_favorites f ON f.product_id=h.id AND f.user_id=:uid
                ORDER BY h.saved DESC,h.id DESC
                """;
        var rows = db.query(sql,args,(r,n) -> new Entry(r.getLong(1),r.getString(2),
                r.getObject(3,LocalDateTime.class).toInstant(ZoneOffset.UTC),r.getString(4),r.getBigDecimal(5),
                r.getString(6),r.getString(7),r.getString(8),r.getString(9),r.getBoolean(10),r.getBoolean(11)));
        return PageResponse.of(rows,page,size,total);
    }

    void delete(long user, boolean favorites, List<Long> products) {
        var keys = ids(products);
        if (favorites) db.queryForList("SELECT id FROM products WHERE id IN (:ids) ORDER BY id FOR UPDATE",
                new MapSqlParameterSource("ids",keys), Long.class);
        db.update("DELETE FROM "+(favorites?"product_favorites":"product_footprints")+
                        " WHERE user_id=:uid AND product_id IN (:ids)",
                new MapSqlParameterSource("uid",user).addValue("ids",keys));
    }
}
