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
import jakarta.validation.constraints.*;
import static com.neighbortrade.module.product.engagement.Engagement.check;

public final class Community {
    private Community() {}
    public record Settings(@NotBlank @Size(max=100) String displayName,
            @NotNull @Size(max=300) String bio,@NotNull @Size(max=80) String signature,
            @NotNull @Size(max=32) String province,@NotNull @Size(max=32) String city,
            @NotNull @Size(max=60) String area,@NotNull @Size(max=10) List<@NotBlank @Size(max=32) String> interests,
            @NotNull @Pattern(regexp="ALL|SALE|GIFT|EXCHANGE") String preference,
            boolean showBio,boolean showCity,boolean showSignature,boolean showInterests,
            boolean showFollowingCount,boolean showFanCount,boolean showFollowing,boolean showFans,
            boolean notifyFans,boolean notifyItems,boolean anonymousReviews,boolean publicReviews) {}
    public record Relation(boolean following,boolean fan,boolean alerts) {}
    public record Identity(long userId,String displayName,Long avatarId,String signature,
                           long listed,Instant latest,Relation relation,List<String> badges) {}
    public record PublicProfile(Identity user,Instant joinedAt,String bio,String city,List<String> interests,
                                Long followingCount,Long fanCount,boolean showFollowing,boolean showFans) {}
    public record Mine(Settings settings,long favorites,long unread,Long avatarId,long followingCount,long fanCount) {}
    public record Member(Identity user,Instant followedAt) {}
    public record Post(long productId,long sellerId,String title,String coverImageUrl,java.math.BigDecimal price,
                       String intentType,String conditionCode,String locationText,Instant publishedAt) {}
    public static void page(int page,int size) {check(page>=0 && page<=100000 && size>=1 && size<=50);}
    public static void safe(String text) {
        check(text==null || (!text.matches("(?is).*(?:[<>]|[\\w.+-]+@[\\w.-]+|(?:\\d[ -]*){8}|(?:微信|电话|住址|qq)[:：\\s]*[a-z0-9]+).*")
                && text.chars().noneMatch(i->Character.isISOControl(i)&&i!='\n'&&i!='\r')));
    }
    public static Instant instant(java.sql.ResultSet rs,String col) throws java.sql.SQLException {
        var t=rs.getObject(col,LocalDateTime.class);return t==null?null:t.toInstant(ZoneOffset.UTC);
    }
}
