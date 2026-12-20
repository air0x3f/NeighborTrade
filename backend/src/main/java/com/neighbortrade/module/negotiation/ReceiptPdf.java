package com.neighbortrade.module.negotiation;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import java.io.*;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;

/** Vector text, embedded CJK subset, deterministic wrapping and repeated page identity. */
final class ReceiptPdf implements Closeable {
    static final String DISCLAIMER="本确认单用于记录NeighborTrade平台内双方确认的交易信息，不代表平台已收款，不作为银行支付凭证或正式发票。";
    static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final PDDocument doc;
    private final PDType0Font font;
    private final TradeReceiptService.Receipt r;
    private PDPageContentStream pen;
    private int y;
    private ReceiptPdf(PDDocument doc,TradeReceiptService.Receipt receipt) throws IOException{
        this.doc=doc;this.r=receipt;
        try(var input=ReceiptPdf.class.getResourceAsStream("/fonts/NotoSansSC-Regular.ttf")){
            font=PDType0Font.load(doc,input);
        }
    }
    static byte[] render(TradeReceiptService.Receipt r)throws IOException{
        try(var doc=new PDDocument();var bytes=new ByteArrayOutputStream()){
            try(var layout=new ReceiptPdf(doc,r)){layout.draw();}
            doc.save(bytes);return bytes.toByteArray();
        }
    }
    static String status(String value){
        return switch(value){
            case "PENDING"->"待卖家确认";case "ACCEPTED"->"已达成，待履约";case "COMPLETED"->"交易已完成";
            case "CANCELLED"->"交易已取消 · 原约定作废";case "EXPIRED"->"已超时";
            case "REJECTED"->"已拒绝";case "CANCEL_PENDING"->"取消协商中";
            case "PLATFORM_REVIEW"->"平台审查中";default->"已终止";
        };
    }
    private void draw()throws IOException{
        page();
        title(r.type()+"   /   "+r.source());
        line("买方 "+r.buyer()+"     卖方 "+r.seller()+"     建立时间 "+DATE.format(r.created())+" UTC");
        line("生成时间 "+DATE.format(r.generated())+" UTC    仅反映生成时状态，请在站内核对最新版本。");
        boolean swap=r.type().equals("一换一");
        boolean agreed=r.accepted();
        String label=swap?"参考价":agreed?"约定价":"申请价";
        title(swap?"物品明细 · 无补差价":"金额明细 · 人民币元");
        room(32);columns("商品","标价","优惠",label);
        for(var item:r.lines()){
            var parts=wrap(item.title(),225,10);
            if(y-24-parts.size()*16<82){
                page();
                columns("商品（续）","标价","优惠",label);
            }
            columns(parts.get(0),money(item.price()),money(item.price().subtract(item.agreed())),money(item.agreed()));
            for(var part:parts.subList(1,parts.size())){text(part,48,y,10);y-=16;}
        }
        if(!swap){
            room(40);columns("合计",money(r.original()),money(r.original().subtract(r.amount())),money(r.amount()));
        }
        title("交接安排 · 隐去联系方式和详细地址");
        boolean found=false;
        for(var a:r.agreements())if("CONFIRMED".equals(a.get("status"))){
            found=true;line("第 "+a.get("version_no")+" 版    "+a.get("trade_method")+"    "+a.get("handover_at")+" UTC");
        }
        if(!found)line("未查到当前生效的交接约定。");
        title("交易进度 · UTC");
        for(var e:r.events())line(DATE.format(e.at())+"     "+e.label());
    }
    private static String money(BigDecimal value){return "¥"+value.setScale(2).toPlainString();}
    private void columns(String name,String price,String discount,String amount)throws IOException{
        text(name,48,y,10);text(price,279,y,10);text(discount,371,y,10);text(amount,463,y,10);y-=21;
    }
    private void page()throws IOException{
        close();
        var p=new PDPage(PDRectangle.A4);doc.addPage(p);pen=new PDPageContentStream(doc,p);
        pen.setNonStrokingColor(0.04f,.33f,.32f);
        text("NeighborTrade   /   交易确认单",46,782,19);
        text(status(r.status()),375,782,12);
        text("交易编号 "+r.id()+"      版本 "+r.version()+"      第 "+doc.getNumberOfPages()+" 页",46,751,10);
        pen.setStrokingColor(.15f,.55f,.49f);pen.moveTo(46,736);pen.lineTo(549,736);pen.stroke();
        pen.setNonStrokingColor(.24f,.32f,.4f);
        int foot=61;
        for(var part:wrap(DISCLAIMER,498,9)){text(part,46,foot,9);foot-=14;}
        y=707;
    }
    private void room(int need)throws IOException{if(y-need<82)page();}
    private void title(String label)throws IOException{
        room(84);y-=12;pen.setNonStrokingColor(.04f,.33f,.32f);text(label,46,y,14);y-=27;pen.setNonStrokingColor(.14f,.2f,.26f);
    }
    private void line(String value)throws IOException{
        for(String part:wrap(value,490,10)){room(22);text(part,48,y,10);y-=18;}
    }
    private String printable(String s)throws IOException{
        var out=new StringBuilder();
        for(int c:s.codePoints().toArray()){
            if(Character.isISOControl(c))continue;
            String item=Character.toString(c);
            try{font.encode(item);out.append(item);}catch(IllegalArgumentException error){out.append('?');}
        }
        return out.toString();
    }
    private java.util.List<String> wrap(String s,int width,int size)throws IOException{
        var parts=new java.util.ArrayList<String>();
        String row="";
        for(int c:printable(s).codePoints().toArray()){
            String next=Character.toString(c);
            if(font.getStringWidth(row+next)*size>width*1000){parts.add(row);row="";}
            row+=next;
        }
        parts.add(row);return parts;
    }
    private void text(String s,int x,int top,int size)throws IOException{
        pen.beginText();pen.setFont(font,size);pen.newLineAtOffset(x,top);pen.showText(printable(s));pen.endText();
    }
    public void close()throws IOException{if(pen!=null){pen.close();pen=null;}}
}
