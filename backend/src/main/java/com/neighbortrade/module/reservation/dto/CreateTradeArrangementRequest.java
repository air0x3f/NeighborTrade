package com.neighbortrade.module.reservation.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** The server derives isKeyChange, version number, actor and lifecycle state. */
public record CreateTradeArrangementRequest(
        @NotNull @Min(0) Integer expectedLatestVersion,
        @NotBlank @Pattern(regexp = "IN_PERSON|MAIL") String tradeMethod,
        Instant handoverAt,
        @Size(max = 255) String handoverLocation,
        @Size(max = 500) String shippingAddress,
        @Size(max = 255) String contactNote,
        @Size(max = 10000) String importantTerms,
        @Size(max = 10000) String notes,
        Instant handoverEndAt, Long spotId
) {
    public CreateTradeArrangementRequest(Integer v,String m,Instant at,String loc,String address,String contact,String terms,String notes,Instant end){
        this(v,m,at,loc,address,contact,terms,notes,end,null);
    }
    public CreateTradeArrangementRequest(Integer version, String method, Instant at, String location,
                                         String address, String contact, String terms, String notes) {
        this(version, method, at, location, address, contact, terms, notes, null);
    }
}
