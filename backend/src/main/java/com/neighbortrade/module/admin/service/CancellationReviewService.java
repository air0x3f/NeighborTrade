package com.neighbortrade.module.admin.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.admin.dto.CancellationReviewResponse.*;
import com.neighbortrade.module.admin.repository.CancellationReviewRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class CancellationReviewService {
    private final CancellationReviewRepository rows;
    public CancellationReviewService(CancellationReviewRepository rows) { this.rows=rows; }
    public PageResponse<Summary> page(AuthenticatedUser actor,int page,int size) {
        admin(actor);
        if(page<0 || size<1 || size>50)throw new ApiException(ErrorCode.VALIDATION_ERROR);
        return rows.page(page,size);
    }
    public Detail detail(AuthenticatedUser actor,Long id) {
        admin(actor);
        var request=rows.find(id).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
        return new Detail(request,rows.notices(id),rows.tasks(id));
    }
    private void admin(AuthenticatedUser actor) {
        if(actor==null)throw new ApiException(ErrorCode.UNAUTHORIZED);
        if(!actor.roles().contains("ADMIN"))throw new ApiException(ErrorCode.FORBIDDEN);
    }
}
