package com.neighbortrade.module.negotiation;

import com.neighbortrade.common.contract.Delivery;
import com.neighbortrade.common.exception.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class DeliveryAndReceiptTest {
    @Test void deliveryMatrix(){
        String[] modes={null,"MEET","MAIL","ANY"};
        for(String a:modes) for(String b:modes) {
            var first=Delivery.any().and(a);
            if("MEET".equals(a)&&"MAIL".equals(b)||"MAIL".equals(a)&&"MEET".equals(b)){
                assertThatThrownBy(()->first.and(b)).isInstanceOf(ApiException.class);
            }else{
                Delivery both=first.and(b);
                assertThat(both.unknown()).isEqualTo(a==null||b==null);
                assertThat(both).isEqualTo(Delivery.any().and(b).and(a));
                if(!both.mode().equals("ANY")) assertThatThrownBy(()->both.requireMethod(both.mode().equals("MAIL")?"IN_PERSON":"MAIL")).isInstanceOf(ApiException.class);
                both.requireMethod(both.mode().equals("MAIL")?"MAIL":"IN_PERSON");
            }
        }
    }

    @Test void multiPage() throws Exception {
        var lines=new ArrayList<TradeReceiptService.Line>();
        for(int n=1;n<=5;n++)lines.add(new TradeReceiptService.Line(n,n,"第"+n+"件"+"跨页中文组合物品演示".repeat(21),
            "SALE",BigDecimal.TEN,BigDecimal.ONE,null));
        var at=LocalDateTime.of(2026,10,1,12,0);
        var sample=new TradeReceiptService.Receipt(9111111111111111111L,"ACCEPTED","组合","甲方","乙方","隔离演示",
            at,at,"123456789012345678901234",true,null,new BigDecimal("50"),new BigDecimal("5"),lines,
            Collections.nCopies(32,new TradeReceiptService.Event(at,"演示约定版本已确认")),
            List.of(Map.of("status","CONFIRMED","shipping_address","禁止导出","trade_method","MAIL","version_no",1,"handover_at",at)),"MAIL",false);
        byte[] bytes=ReceiptPdf.render(sample);
        String file=System.getenv("NT_SAMPLE_PDF");
        if(file!=null)java.nio.file.Files.write(java.nio.file.Path.of(file),bytes);
        try(var doc=Loader.loadPDF(bytes)){
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            var renderer=new PDFRenderer(doc);
            for(int i=1;i<=doc.getNumberOfPages();i++){
                var reader=new PDFTextStripper();reader.setStartPage(i);reader.setEndPage(i);
                assertThat(reader.getText(doc)).contains("9111111111111111111","第 "+i+" 页","不代表平台已收款").doesNotContain("禁止导出");
                assertThat(renderer.renderImage(i-1).getWidth()).isGreaterThan(500);
            }
        }
    }
}
