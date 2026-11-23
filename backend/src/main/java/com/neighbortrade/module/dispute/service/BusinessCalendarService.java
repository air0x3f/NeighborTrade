package com.neighbortrade.module.dispute.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.dispute.repository.GovernanceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

/** Calendar days use Asia/Shanghai; instants are persisted in UTC. No weekend-only fallback. */
@Service
public class BusinessCalendarService {
    private final GovernanceRepository db;
    private final SnowflakeIdGenerator ids;
    private final ObjectMapper json;
    public BusinessCalendarService(GovernanceRepository db,SnowflakeIdGenerator ids,ObjectMapper json) {
        this.db=db; this.ids=ids; this.json=json;
    }
    @Transactional
    public void installBundled() {
        for(int year:new int[]{2026,2027}) {
            if(!db.rows("SELECT id FROM business_calendar_releases WHERE calendar_year=?",year).isEmpty())continue;
            try(var input=getClass().getResourceAsStream("/calendar/china-"+year+".json")) {
                if(input==null)throw new IllegalStateException("Missing official calendar");
                var data=json.readTree(input);long id=ids.nextId();
                db.change("INSERT INTO business_calendar_releases(id,calendar_year,source_url,source_title,source_sha256,coverage_start,coverage_end) VALUES (?,?,?,?,?,?,?)",
                    id,year,data.path("sourceUrl").asText(),data.path("sourceTitle").asText(),data.path("sha256").asText(),LocalDate.of(year,1,1),LocalDate.of(year,12,31));
                for(var day:data.path("days"))db.change("INSERT INTO business_calendar_dates(calendar_date,calendar_release_id,is_workday,day_type) VALUES (?,?,?,?)",
                    LocalDate.parse(day.path("date").asText()),id,day.path("workday").asBoolean(),day.path("type").asText());
            } catch(java.io.IOException e) { throw new IllegalStateException("Could not load verified calendar",e); }
        }
    }
    public LocalDateTime addWorkingDays(LocalDateTime utc,int days) {
        if(days<1 || days>30)throw new IllegalArgumentException("Invalid working-day count");
        ZonedDateTime start=utc.toInstant(ZoneOffset.UTC).atZone(ZoneId.of("Asia/Shanghai"));
        LocalDate date=start.toLocalDate();int count=0;
        while(count<days) {
            date=date.plusDays(1);
            var result=db.rows("SELECT is_workday FROM business_calendar_dates WHERE calendar_date=?",date);
            if(result.size()!=1)throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE,"Official calendar missing for "+date+"; administrator action required");
            Object working=result.get(0).get("is_workday");
            if(Boolean.TRUE.equals(working) || working instanceof Number n && n.intValue()==1)count++;
        }
        return LocalDateTime.of(date,start.toLocalTime()).atZone(start.getZone()).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
