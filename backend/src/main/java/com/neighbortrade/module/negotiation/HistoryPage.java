package com.neighbortrade.module.negotiation;

import java.util.*;

/** The cursor is the last visible key. Re-resolve it inside the caller's SQL scope. */
public record HistoryPage(List<Map<String,Object>> content, String nextCursor, long total) {
    static HistoryPage read(TradingStore db,String select,String from,List<Object> params,String time,
                            String key,Long before,int size) {
        TradingStore.check(size>0 && size<=100);
        long total=db.count("SELECT COUNT(*) "+from,params.toArray());
        var values=new ArrayList<>(params);
        if(before!=null) {
            values.add(before);
            var anchor=db.one("SELECT "+time+" AS stamp "+from+" AND "+key+"=?",values.toArray());
            from+=" AND ("+time+"<? OR ("+time+"=? AND "+key+"<?))";
            values.remove(values.size()-1);
            values.add(anchor.get("stamp"));
            values.add(anchor.get("stamp"));
            values.add(before);
        }
        values.add(size+1);
        var rows=db.rows(select+" "+from+" ORDER BY "+time+" DESC,"+key+" DESC LIMIT ?",values.toArray());
        boolean more=rows.size()>size;
        String next=more?rows.get(size-1).get(key.substring(key.indexOf('.')+1)).toString():null;
        return new HistoryPage(more?rows.subList(0,size):rows,next,total);
    }
}
