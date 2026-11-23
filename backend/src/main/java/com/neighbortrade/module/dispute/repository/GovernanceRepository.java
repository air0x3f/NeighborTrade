package com.neighbortrade.module.dispute.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;

/** Parameterized SQL access for case workflows. Callers supply only constant SQL/allowlisted identifiers. */
@Repository
public class GovernanceRepository {
    private final JdbcTemplate jdbc;
    public GovernanceRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public List<Map<String,Object>> rows(String sql,Object... args) { return jdbc.queryForList(sql,args); }
    public Map<String,Object> one(String sql,Object... args) { return rows(sql,args).stream().findFirst().orElseThrow(
        () -> new com.neighbortrade.common.exception.ApiException(com.neighbortrade.common.api.ErrorCode.NOT_FOUND)); }
    public int change(String sql,Object... args) { return jdbc.update(sql,args); }
    public LocalDateTime now() { return jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)",LocalDateTime.class); }
    public static long id(Map<String,Object> row,String key) { return ((Number)row.get(key)).longValue(); }
    public static LocalDateTime time(Map<String,Object> row,String key) {
        Object value=row.get(key); return value==null?null:value instanceof Timestamp t?t.toLocalDateTime():(LocalDateTime)value;
    }
    public static Object view(Object value) {
        if(value instanceof Map<?,?> source) { var result=new LinkedHashMap<String,Object>();
            source.forEach((key,item)-> { String[] parts=key.toString().split("_"); StringBuilder camel=new StringBuilder(parts[0]);
                for(int i=1;i<parts.length;i++)camel.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
                result.put(camel.toString(),view(item)); }); return result; }
        if(value instanceof List<?> list) return list.stream().map(GovernanceRepository::view).toList();
        if(value instanceof Timestamp t) return t.toLocalDateTime().toInstant(ZoneOffset.UTC);
        return value;
    }
}
