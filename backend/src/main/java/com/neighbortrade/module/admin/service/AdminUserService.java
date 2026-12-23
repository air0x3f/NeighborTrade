package com.neighbortrade.module.admin.service;
import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.admin.repository.AdminUserRepository;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Service
public class AdminUserService {
    private final AdminUserRepository repo; private final AccountAccessService access; private final SnowflakeIdGenerator ids;
    public AdminUserService(AdminUserRepository repo,AccountAccessService access,SnowflakeIdGenerator ids) { this.repo=repo;this.access=access;this.ids=ids; }
    private static void admin(AuthenticatedUser a) { if(a==null || !a.roles().contains("ADMIN"))throw new ApiException(ErrorCode.FORBIDDEN); }
    private static void page(int page,int size) { if(page<0 || page>100000 || size<1 || size>100)throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    public Object users(AuthenticatedUser a,String term,int page,int size) { admin(a);page(page,size);if(term==null)term="";if(term.length()>100)throw new ApiException(ErrorCode.VALIDATION_ERROR);return PageResponse.of(repo.users(term,page*size,size),page,size,repo.count(term)); }
    @Transactional public void grant(AuthenticatedUser a,long user,String role) {
        admin(a);if(!Set.of("USER","AUDITOR","ADMIN","OPERATOR").contains(role))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var capabilities=access.access(user);if(!capabilities.canTrade() || !capabilities.canPublish() || !capabilities.canCommunicate())throw new ApiException(ErrorCode.ACCOUNT_RESTRICTED);
        if(repo.grant(user,role,a.id())==1)repo.record(ids.nextId(),a.id(),user,role);
    }
    public Object audit(AuthenticatedUser a,int page,int size) { admin(a);page(page,size);return PageResponse.of(repo.audit(page*size,size),page,size,repo.auditCount()); }
    public Object calendars(AuthenticatedUser a) { admin(a);return repo.calendars(); }
}
