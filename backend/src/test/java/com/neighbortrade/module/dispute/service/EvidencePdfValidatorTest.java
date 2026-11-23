package com.neighbortrade.module.dispute.service;
import org.junit.jupiter.api.Test;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;
class EvidencePdfValidatorTest {
    private byte[] pdf(boolean active,boolean empty) throws Exception {
        try(var document=new PDDocument();var out=new ByteArrayOutputStream()) {
            if(!empty)document.addPage(new PDPage());
            if(active)document.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('test')"));
            document.save(out);return out.toByteArray();
        }
    }
    @Test void acceptsAParsedStaticDocument() throws Exception {assertThatCode(()->EvidencePdfValidator.validate(pdf(false,false))).doesNotThrowAnyException();}
    @Test void rejectsAHeaderWithoutPdfStructure() {assertThatThrownBy(()->EvidencePdfValidator.validate("%PDF-1.7\nnot a document".getBytes(StandardCharsets.US_ASCII))).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);}
    @Test void rejectsActiveAndEmptyDocuments() throws Exception {
        assertThatThrownBy(()->EvidencePdfValidator.validate(pdf(true,false))).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
        assertThatThrownBy(()->EvidencePdfValidator.validate(pdf(false,true))).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
    }
    @Test void rejectsATruncatedDocument() throws Exception {
        byte[] valid=pdf(false,false);assertThatThrownBy(()->EvidencePdfValidator.validate(java.util.Arrays.copyOf(valid,valid.length/2))).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
    }
}
