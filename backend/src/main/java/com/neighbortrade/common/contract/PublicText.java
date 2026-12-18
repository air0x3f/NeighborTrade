package com.neighbortrade.common.contract;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;

/** Reject obvious contact details and markup in newly supplied public copy. */
public final class PublicText {
    private PublicText(){}
    public static void safe(String text) {
        if(text!=null && (text.matches("(?is).*(?:[<>]|[\\w.+-]+@[\\w.-]+|(?:\\d[ -]*){8}|(?:微信|电话|住址|qq)[:：\\s]*[a-z0-9]+).*")
                || text.chars().anyMatch(i->Character.isISOControl(i)&&i!='\n'&&i!='\r')))throw new ApiException(ErrorCode.VALIDATION_ERROR);
    }
}
