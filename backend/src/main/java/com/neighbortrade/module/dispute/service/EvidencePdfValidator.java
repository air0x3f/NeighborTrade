package com.neighbortrade.module.dispute.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;

/** Parse the cross-reference structure strictly; a PDF header alone is insufficient. */
final class EvidencePdfValidator {
    private EvidencePdfValidator() { }
    static void validate(byte[] bytes) {
        String trailer=new String(bytes,Math.max(0,bytes.length-1024),Math.min(1024,bytes.length),java.nio.charset.StandardCharsets.ISO_8859_1);
        if(!trailer.stripTrailing().endsWith("%%EOF"))throw new ApiException(ErrorCode.VALIDATION_ERROR,"PDF文档不完整，请重新导出后上传");
        try (var input=new RandomAccessReadBuffer(bytes)) {
            var parser=new StrictParser(input);
            try(var document=parser.parse()) {
                if(document.isEncrypted() || document.getNumberOfPages()<1 || document.getNumberOfPages()>200
                    || document.getDocumentCatalog().getOpenAction()!=null
                    || document.getDocumentCatalog().getCOSObject().containsKey(org.apache.pdfbox.cos.COSName.AA)
                    || document.getDocumentCatalog().getCOSObject().containsKey(org.apache.pdfbox.cos.COSName.AF))throw new java.io.IOException("Unsupported PDF features");
                long decoded=0;
                for(var page:document.getPages()) {
                    if(page.getCOSObject().containsKey(org.apache.pdfbox.cos.COSName.AA) || !page.getAnnotations().isEmpty())throw new java.io.IOException("Interactive PDF is not accepted");
                    try(var content=page.getContents()) {
                        byte[] chunk=new byte[8192];int count;
                        while((count=content.read(chunk))!=-1)if((decoded+=count)>16*1024*1024)throw new java.io.IOException("Decoded PDF content is too large");
                    }
                }
                var names=document.getDocumentCatalog().getNames();
                if(names!=null && (names.getJavaScript()!=null || names.getEmbeddedFiles()!=null))throw new java.io.IOException("Active or embedded content is not accepted");
            }
        } catch(java.io.IOException | RuntimeException failure) {
            var error=new ApiException(ErrorCode.VALIDATION_ERROR,"请上传有效、未加密且不含交互或嵌入文件的PDF（1–200页）");
            error.initCause(failure);
            throw error;
        }
    }
    private static final class StrictParser extends PDFParser {
        StrictParser(RandomAccessReadBuffer input) throws java.io.IOException { super(input);setLenient(false); }
    }
}
