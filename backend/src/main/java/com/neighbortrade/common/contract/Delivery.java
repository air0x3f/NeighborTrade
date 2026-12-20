package com.neighbortrade.common.contract;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;

/** Intersection of known constraints. Missing input never broadens a known restriction. */
public record Delivery(String mode, boolean unknown) {
    public static Delivery any() { return new Delivery("ANY",false); }

    public Delivery and(Object value) {
        if(value==null) return new Delivery(mode,true);
        if("ANY".equals(value) || mode.equals(value)) return this;
        if("ANY".equals(mode) && ("MEET".equals(value) || "MAIL".equals(value)))
            return new Delivery(value.toString(),unknown);
        throw new ApiException(ErrorCode.CONFLICT,"交付方式冲突，请选择支持相同方式的商品或拆分交易");
    }

    public void requireMethod(String method) {
        and("IN_PERSON".equals(method) ? "MEET" : method);
    }
}
