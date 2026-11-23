package com.neighbortrade.module.reservation.repository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
@Repository
public class ExchangeRepository {
    private final JdbcTemplate jdbc;
    public ExchangeRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public List<Map<String,Object>> rows(String sql,Object... args) { return jdbc.queryForList(sql,args); }
    public Map<String,Object> one(String sql,Object... args) { return rows(sql,args).stream().findFirst().orElseThrow(()->new com.neighbortrade.common.exception.ApiException(com.neighbortrade.common.api.ErrorCode.NOT_FOUND)); }
    public int change(String sql,Object... args) { return jdbc.update(sql,args); }
    public java.time.LocalDateTime now() { return jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)",java.time.LocalDateTime.class); }
    public static long id(Map<String,Object> row,String key) { return ((Number)row.get(key)).longValue(); }
    public static java.time.LocalDateTime time(Map<String,Object> row,String key) { Object v=row.get(key);return v instanceof java.sql.Timestamp t?t.toLocalDateTime():(java.time.LocalDateTime)v; }
}
