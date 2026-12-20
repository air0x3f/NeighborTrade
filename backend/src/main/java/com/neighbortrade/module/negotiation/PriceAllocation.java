package com.neighbortrade.module.negotiation;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Allocate the discount, never the gross amount. Work entirely in integer cents. */
public final class PriceAllocation {
    private PriceAllocation(){}
    public record Line(long id, BigDecimal price, BigDecimal floor) {}
    private record Share(long id,long cents,java.math.BigInteger remainder){}
    public static Map<Long,BigDecimal> split(List<Line> lines,BigDecimal total) {
        long gross=0,capacity=0;
        for(Line item:lines){
            long price=cents(item.price),min=cents(item.floor);
            if(min<0 || min>price)throw new ApiException(ErrorCode.VALIDATION_ERROR);
            gross+=price;capacity+=price-min;
        }
        long cut=gross-cents(total);
        if(cut<=0 || cut>capacity)throw new ApiException(ErrorCode.VALIDATION_ERROR,"该金额不符合报价条件");
        var shares=new ArrayList<Share>();
        long rest=cut;
        for(Line item:lines){
            var cap=item.price.subtract(item.floor).movePointRight(2).toBigIntegerExact();
            var pair=cap.multiply(java.math.BigInteger.valueOf(cut)).divideAndRemainder(java.math.BigInteger.valueOf(capacity));
            long part=pair[0].longValueExact();
            shares.add(new Share(item.id,cents(item.price)-part,pair[1]));
            rest-=part;
        }
        shares.sort(Comparator.comparing(Share::remainder).reversed().thenComparingLong(Share::id));
        var result=new TreeMap<Long,BigDecimal>();
        for(Share item:shares) {
            if(result.put(item.id,BigDecimal.valueOf(item.cents-(rest-->0?1:0),2))!=null)
                throw new ApiException(ErrorCode.VALIDATION_ERROR);
        }
        return result;
    }
    static long cents(BigDecimal value){
        if(value==null || value.scale()>2 || value.scale()<0 || value.precision()>12)
            throw new ApiException(ErrorCode.VALIDATION_ERROR);
        return value.movePointRight(2).longValueExact();
    }
}
