package com.neighbortrade.module.__MODULE__.service;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.module.__MODULE__.dto.__FEATURE__Response;
import com.neighbortrade.module.__MODULE__.repository.__FEATURE__Repository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class __FEATURE__Service {
    private final __FEATURE__Repository repository;
    public __FEATURE__Service(__FEATURE__Repository repository) { this.repository=repository; }
    @Transactional(readOnly=true) public __FEATURE__Response query(AuthenticatedUser actor) {
        if(actor==null)throw new ApiException(ErrorCode.UNAUTHORIZED);
        if(!actor.roles().contains("__ROLE__"))throw new ApiException(ErrorCode.FORBIDDEN);
        // Add object-level visibility/state validation for the concrete feature.
        return repository.query(actor.id());
    }
}
