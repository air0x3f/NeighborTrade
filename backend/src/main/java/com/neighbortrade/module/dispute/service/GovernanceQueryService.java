package com.neighbortrade.module.dispute.service;
import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.dispute.repository.GovernanceRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import java.util.*;
@Service
public class GovernanceQueryService {
    private final GovernanceRepository db;
    public GovernanceQueryService(GovernanceRepository db) { this.db=db; }
    public Object page(String kind,AuthenticatedUser actor,int page,int size) {
        if(page<0 || page>100000 || size<1 || size>100)throw new ApiException(ErrorCode.VALIDATION_ERROR);
        boolean admin=actor.roles().contains("ADMIN");String from;String where;List<Object> args=new ArrayList<>();
        switch(kind) {
            case "cases" -> { from="dispute_cases c JOIN reservations r ON r.id=c.reservation_id";where=admin?"":" WHERE r.buyer_id=? OR r.seller_id=?";if(!admin){args.add(actor.id());args.add(actor.id());} }
            case "appeals" -> { from="appeals c";where=admin?"":" WHERE c.appellant_id=?";if(!admin)args.add(actor.id()); }
            case "punishments" -> { from="punishments c";where=admin?"":" WHERE c.user_id=?";if(!admin)args.add(actor.id()); }
            case "association-cases" -> { from="account_association_cases c";where=admin?"":" WHERE c.primary_user_id=? OR c.suspected_user_id=?";if(!admin){args.add(actor.id());args.add(actor.id());} }
            default -> throw new ApiException(ErrorCode.NOT_FOUND);
        }
        long total=((Number)db.one("SELECT COUNT(*) AS total FROM "+from+where,args.toArray()).get("total")).longValue();
        args.add(size);args.add(page*size);
        return PageResponse.of(db.rows("SELECT c.* FROM "+from+where+" ORDER BY c.id DESC LIMIT ? OFFSET ?",args.toArray()),page,size,total);
    }
}
