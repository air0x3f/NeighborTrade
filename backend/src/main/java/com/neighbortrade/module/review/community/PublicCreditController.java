package com.neighbortrade.module.review.community;

import com.neighbortrade.common.api.*;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import java.util.*;

@RestController
@RequestMapping("/api/people/{userId}")
public class PublicCreditController {
    private final PublicCredit credit;
    private final ReviewRead read;
    public PublicCreditController(PublicCredit credit,ReviewRead read){this.credit=credit;this.read=read;}
    @GetMapping("/credit")
    public ApiResponse<PublicCredit.Report> report(@PathVariable long userId){
        return ApiResponse.success(credit.report(userId));
    }
    @GetMapping("/reviews")
    public ApiResponse<PageResponse<ReviewRead.Published>> published(@PathVariable long userId,
            @RequestParam(defaultValue="ALL") String filter,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size){
        return ApiResponse.success(read.published(userId,filter,page,size));
    }
}
