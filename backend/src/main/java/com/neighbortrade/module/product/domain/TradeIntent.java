package com.neighbortrade.module.product.domain;
import java.math.BigDecimal;
import java.util.Set;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
public record TradeIntent(String type,String terms) {
    public static TradeIntent validate(String type,String terms,BigDecimal price) {
        String kind=type==null?(price!=null && price.signum()==0?"GIFT":"SALE"):type;
        String conditions=terms==null || terms.isBlank()?null:terms.strip();
        if(!Set.of("SALE","GIFT","EXCHANGE").contains(kind) || price==null
            || ("GIFT".equals(kind) && price.signum()!=0) || ("EXCHANGE".equals(kind) && conditions==null)
            || (conditions!=null && conditions.length()>2000))throw new ApiException(ErrorCode.VALIDATION_ERROR,"赠送价格必须为0；交换须填写不超过2000字的条件");
        return new TradeIntent(kind,conditions);
    }
}
