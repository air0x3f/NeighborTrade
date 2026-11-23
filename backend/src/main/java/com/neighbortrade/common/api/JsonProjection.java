package com.neighbortrade.common.api;
import java.util.*;
import java.sql.Timestamp;
import java.time.ZoneOffset;

/** Converts private SQL projections to consistent camel-case API fields and UTC instants. */
public final class JsonProjection {
    private JsonProjection() { }
    public static Object view(Object value) {
        if(value instanceof PageResponse<?> page)return PageResponse.of(page.content().stream().map(JsonProjection::view).toList(),page.page(),page.size(),page.totalElements());
        if(value instanceof Map<?,?> source) { var result=new LinkedHashMap<String,Object>();
            source.forEach((key,item)-> { String[] parts=key.toString().split("_"); StringBuilder camel=new StringBuilder(parts[0]);
                for(int i=1;i<parts.length;i++)camel.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
                result.put(camel.toString(),view(item)); });return result; }
        if(value instanceof List<?> list)return list.stream().map(JsonProjection::view).toList();
        if(value instanceof Timestamp t)return t.toLocalDateTime().toInstant(ZoneOffset.UTC);
        return value;
    }
}
