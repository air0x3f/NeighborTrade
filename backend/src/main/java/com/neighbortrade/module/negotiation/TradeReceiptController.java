package com.neighbortrade.module.negotiation;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import static com.neighbortrade.common.api.ApiResponse.success;

import org.springframework.http.*;

@RestController
@RequestMapping("/api/trading")
public class TradeReceiptController {
    private final TradeReceiptService receipts;
    public TradeReceiptController(TradeReceiptService receipts){this.receipts=receipts;}
    @GetMapping("/{id}")
    public ApiResponse<TradeReceiptService.Receipt> receipt(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable long id){
        return success(receipts.get(me,id));
    }
    @GetMapping(value="/{id}/receipt.pdf",produces="application/pdf")
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable long id) throws java.io.IOException {
        var receipt=receipts.get(me,id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .header("Content-Disposition","attachment; filename=NeighborTrade-"+receipt.id()+"-"+receipt.version()+".pdf")
            .contentType(MediaType.APPLICATION_PDF).body(ReceiptPdf.render(receipt));
    }
}
