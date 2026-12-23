package com.neighbortrade.module.operations;

import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.io.*;
import java.util.zip.*;
import static com.neighbortrade.module.operations.OperationsService.*;
import static com.neighbortrade.common.api.ErrorCode.*;

@Service
public class OperationsExport {
    private final OperationsMetrics metrics;
    private final JdbcTemplate db;
    public OperationsExport(OperationsMetrics metrics,JdbcTemplate db){this.metrics=metrics;this.db=db;}
    private static final Map<String,String> LABELS=Map.ofEntries(
        Map.entry("registrations","注册人数"),Map.entry("activeBuyers","预约买家人数"),
        Map.entry("published","最近上架件数"),Map.entry("reservations","预约根数"),Map.entry("accepted","接受根数"),
        Map.entry("completed","完成根数"),Map.entry("items","完成件数"),Map.entry("amount","完成出售额（元，非收入）"),
        Map.entry("swaps","完成换物根数"),Map.entry("cancelled","取消根数"),Map.entry("verified","核销预约数"),
        Map.entry("reports","新增举报数"),Map.entry("minutes","已结举报平均分钟"),Map.entry("views","有效浏览次（UTC日）"),
        Map.entry("favorites","新增收藏次（UTC日）"),Map.entry("inquiryBase","议价单数"),Map.entry("demandBase","需求数"),
        Map.entry("completionRate","预约七日完成率"),Map.entry("retentionRate","预约买家七日复约率"),
        Map.entry("demandRate","需求七日转化率"),Map.entry("inquiryRate","议价七日转化率"),
        Map.entry("listed","当前可预约件数"),Map.entry("dead","当前死亡任务数"),Map.entry("overdue","当前逾期任务数"),
        Map.entry("pendingProducts","当前待审商品数"),Map.entry("openReports","当前未结举报数"));
    static String safe(String s){
        return s.stripLeading().matches("(?s)^[-=+@].*") || s.startsWith("\t") || s.startsWith("\r") ? "'"+s:s;
    }
    static byte[] file(List<List<String>> rows,boolean xlsx){
        valid(rows.size()<=200);
        if(!xlsx){
            var b=new StringBuilder("\ufeff");
            for(var row:rows)b.append(String.join(",",row.stream().map(x->"\""+safe(x).replace("\"","\"\"")+"\"").toList())).append("\r\n");
            return b.toString().getBytes(StandardCharsets.UTF_8);
        }
        var bytes=new ByteArrayOutputStream();
        String ns="http://schemas.openxmlformats.org/", sheet=ns+"spreadsheetml/2006/main";
        String rel=ns+"officeDocument/2006/relationships";
        String types="application/vnd.openxmlformats-officedocument.spreadsheetml.";
        try(var zip=new ZipOutputStream(bytes)){
            write(zip,"[Content_Types].xml","<Types xmlns='"+ns+"package/2006/content-types'><Default Extension='rels' ContentType='application/vnd.openxmlformats-package.relationships+xml'/><Default Extension='xml' ContentType='application/xml'/><Override PartName='/xl/workbook.xml' ContentType='"+types+"sheet.main+xml'/><Override PartName='/xl/worksheets/sheet1.xml' ContentType='"+types+"worksheet+xml'/></Types>");
            String links="<Relationships xmlns='"+ns+"package/2006/relationships'><Relationship Id='rId1' Type='"+rel;
            write(zip,"_rels/.rels",links+"/officeDocument' Target='xl/workbook.xml'/></Relationships>");
            write(zip,"xl/_rels/workbook.xml.rels",links+"/worksheet' Target='worksheets/sheet1.xml'/></Relationships>");
            write(zip,"xl/workbook.xml","<workbook xmlns='"+sheet+"' xmlns:r='"+rel+"'><sheets><sheet name='运营汇总' sheetId='1' r:id='rId1'/></sheets></workbook>");
            var xml=new StringBuilder("<worksheet xmlns='"+sheet+"'><cols><col min='1' max='5' width='32' customWidth='1'/></cols><sheetData>");
            for(var row:rows){
                xml.append("<row>");
                for(var cell:row)xml.append("<c t='inlineStr'><is><t xml:space='preserve'>")
                    .append(cell.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")).append("</t></is></c>");
                xml.append("</row>");
            }
            write(zip,"xl/worksheets/sheet1.xml",xml+"</sheetData></worksheet>");
        }catch(IOException ex){throw new UncheckedIOException(ex);}
        return bytes.toByteArray();
    }
    private static void write(ZipOutputStream zip,String name,String body)throws IOException{
        zip.putNextEntry(new ZipEntry(name));zip.write(body.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
    private static String val(Object v){return Objects.toString(v,"暂无可比数据或样本受限");}
    @Transactional
    public String create(AuthenticatedUser u,OperationsMetrics.Filter f,String format,UUID request){
        access(u,"ADMIN");
        valid(Set.of("csv","xlsx").contains(format));
        String key=request.toString();
        String scope=f.range();
        db.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,u.id());
        var old=db.queryForList("SELECT actor,scope_text,format_code FROM ops_downloads WHERE ticket=?",key);
        if(!old.isEmpty()){
            var r=old.get(0);
            check(id(r,"actor")==u.id()&&scope.equals(r.get("scope_text"))&&format.equals(r.get("format_code")),CONFLICT);
            return key;
        }
        check(db.queryForObject("SELECT COUNT(*) FROM ops_commands WHERE actor=? AND request_id=?",Long.class,u.id(),key)==0,CONFLICT);
        var board=metrics.board(u,f);
        var rows=new ArrayList<List<String>>();
        rows.add(List.of("范围",scope));rows.add(List.of("生成时间 UTC",board.refreshed()));
        rows.add(List.of("口径","交易按主根；金额排除赠送和换物；低样本日不列出；前期等长"));
        rows.add(List.of("指标","本期","前期"));
        board.current().values().forEach((k,v)->rows.add(List.of(LABELS.getOrDefault(k,k),val(v),val(board.previous().values().get(k)))));
        board.snapshot().forEach((k,v)->rows.add(List.of(LABELS.getOrDefault(k,k),val(v))));
        rows.add(List.of("日期","完成根数","完成件数","完成出售额（元）"));
        board.current().days().forEach(r->rows.add(List.of(val(r.get("dayKey")),val(r.get("completed")),val(r.get("items")),val(r.get("amount")))));
        rows.add(List.of("分类编号","分类名","预约根数"));
        board.current().popular().forEach(r->rows.add(List.of(val(r.get("categoryId")),val(r.get("name")),val(r.get("reservations")))));
        db.update("INSERT INTO ops_downloads VALUES(?,?,UTC_TIMESTAMP(3)+INTERVAL 5 MINUTE,?,?,?)",key,u.id(),scope,format,file(rows,format.equals("xlsx")));
        db.update("INSERT INTO ops_commands(actor,request_id,fingerprint,action_code,target,summary,result_id) VALUES(?,?,SHA2(?,256),'EXPORT',0,?,0)",u.id(),key,scope,format+" "+scope);
        return key;
    }
    public ResponseEntity<byte[]> download(AuthenticatedUser u,UUID ticket){
        access(u,"ADMIN");
        var files=db.queryForList("""
            SELECT format_code,payload FROM ops_downloads d WHERE actor=? AND ticket=? AND expires>UTC_TIMESTAMP(3)
             AND EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON ur.role_id=r.id WHERE ur.user_id=d.actor AND r.role_code='ADMIN')
            """,u.id(),ticket.toString());
        check(!files.isEmpty(),NOT_FOUND);
        var f=files.get(0);String fmt=f.get("format_code").toString();
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename=operations."+fmt)
          .cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(fmt.equals("csv")?"text/csv;charset=UTF-8":"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
          .body((byte[])f.get("payload"));
    }
    @Scheduled(fixedDelay=60000,initialDelay=60000)
    public void purge(){db.update("DELETE FROM ops_downloads WHERE expires<=UTC_TIMESTAMP(3) LIMIT 500");}
}
