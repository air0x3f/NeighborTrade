package com.neighbortrade.integration;

import com.neighbortrade.support.CompletedTradeFixture;
import org.junit.jupiter.api.Test;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.ResultActions;

class GuideTest extends CompletedTradeFixture {
    ResultActions guide() throws Exception {
        return mvc.perform(get("/api/my/price-guide?condition=GOOD&categoryId="+category)
                .header("Authorization",token(seller))).andExpect(status().isOk());
    }

    @Test void listingOnly() throws Exception {
        long[] owners={buyer,seller,outsider,user(),user()};
        try {
            for (int i=1;i<=11;i++) {
                jdbc.update("""
                    INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                    province_code,city_code,district_code,location_text,audit_status,listing_status,published_at)
                    VALUES (?,?,?,'sample','fixture',?,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED',UTC_TIMESTAMP())
                    """,ids.nextId(),i==11?owners[4]:owners[i%4],category,i==10?100001:i==11?100:i*10);
                if(i>=9 && i<=10) guide().andExpect(jsonPath("$.data.band").value("INSUFFICIENT"));
            }
            guide().andExpect(jsonPath("$.data.median").value(55))
                .andExpect(jsonPath("$.data.lower").value(32.5)).andExpect(jsonPath("$.data.upper").value(77.5))
                .andExpect(jsonPath("$.data.basis").value("LISTING"));
            jdbc.update("UPDATE products SET listing_status='DELISTED' WHERE category_id=? AND seller_id=?",category,owners[4]);
            guide().andExpect(jsonPath("$.data.band").value("INSUFFICIENT"));
        } finally {
            jdbc.update("DELETE FROM products WHERE category_id=? AND id<>?",category,product);
        }
    }

    @Test void noOutbound() throws Exception {
        mvc.perform(get("/api/assistant/listing/status").header("Authorization",token(seller)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.vision").value(false));
        mvc.perform(post("/api/assistant/listing").header("Authorization",token(seller))
            .contentType("application/json").content("{\"item\":\"键盘\",\"consent\":false}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.source").value("RULE"));
        mvc.perform(get("/api/my/price-guide?condition=GOOD&categoryId="+category)).andExpect(status().isUnauthorized());
    }
}
