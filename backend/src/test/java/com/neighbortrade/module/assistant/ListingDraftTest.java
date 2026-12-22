package com.neighbortrade.module.assistant;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;

class ListingDraftTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final ListingDraft.ListingInput text = new ListingDraft.ListingInput("键盘，有划痕","润色",true,false,null);
    private static final String VALID = """
        {"title":"键盘","description":"键盘有划痕","category":"电脑办公","observation":"","verify":"请确认接口"}
        """;

    String image(int size) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(size,20,BufferedImage.TYPE_INT_RGB),"jpeg",bytes);
        bytes.write("hidden metadata".getBytes());
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    @Test void onlyCleanCopies() throws Exception {
        assertThatThrownBy(()->ListingDraft.clean("AA==")).isInstanceOf(IOException.class);
        assertThatThrownBy(()->ListingDraft.clean(image(769))).isInstanceOf(IOException.class);
        assertThat(new String(Base64.getDecoder().decode(ListingDraft.clean(image(64))),
                java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("hidden metadata");
    }

    @Test void strictOutput() throws Exception {
        for (String value : List.of("{}", "[]", VALID.replace("电脑办公","不存在"),
                VALID.replace("键盘","键盘999"), VALID.replace("键盘","正品"), VALID.replace("键盘",""),
                VALID.replace("键盘","键".repeat(181)), VALID.replace("\"键盘\"","null"),
                VALID.replace("\"\"","\"疑似黑色\""), VALID.replace("请确认接口","微信"))) {
            assertThat(ListingDraft.validate(mapper.readTree(value),text,"LOCAL")).isSameAs(ListingDraft.LOCAL);
        }
        for (String value : List.of("", "   ", "底价100元","联系方式 123456789","a@b","商品".repeat(200))) {
            assertThat(new ListingDraft.ListingInput(value,"润色",true,false,"").allowed(true)).isFalse();
        }
        assertThat(new ListingDraft.ListingInput("键盘","润色",false,true,"x").allowed(true)).isFalse();
        assertThat(new ListingDraft.ListingInput("键盘","润色",true,false,"x").allowed(true)).isFalse();
        assertThat(new ListingDraft.ListingInput("键盘","润色",true,true,"x".repeat(600001)).allowed(true)).isFalse();
        assertThat(new ListingDraft.ListingInput("键盘","其他",true,false,null).allowed(true)).isFalse();
    }

    @Test void compatibleHttpAndConsent() throws Exception {
        var received = new AtomicReference<JsonNode>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions", exchange -> {
            var request = mapper.readTree(exchange.getRequestBody());
            received.set(request);
            var message = request.path("messages").get(1).get("content");
            String response = message.isArray()?VALID.replace("\"\"","\"疑似黑色\""):VALID;
            byte[] bytes = mapper.writeValueAsBytes(Map.of("choices", List.of(Map.of("message",Map.of("content",response)))));
            exchange.sendResponseHeaders(200,bytes.length);
            try(var output=exchange.getResponseBody()){output.write(bytes);}
        });
        server.start();
        try {
            var client=new AssistantModelClient(mapper,"http://127.0.0.1:"+server.getAddress().getPort()+"/v1","qwen3-vl-plus","");
            var adviser=new ListingAdvisor(client,4);
            var photo=new ListingDraft.ListingInput("键盘","分段",true,true,image(100));
            assertThat(adviser.generate(1,photo)).isSameAs(ListingDraft.LOCAL);
            assertThat(received.get()).isNull();
            assertThat(adviser.generate(1,text).description()).isEqualTo("键盘有划痕");
            assertThat(received.get().path("messages").get(1).get("content").isTextual()).isTrue();
            ReflectionTestUtils.setField(adviser,"vision",true);
            assertThat(adviser.generate(1,photo).observation()).isEqualTo("疑似黑色");
            assertThat(received.get().at("/messages/1/content/1/image_url/url").asText()).startsWith("data:image/jpeg;base64,");
            assertThat(received.get().path("enable_thinking").asBoolean(true)).isFalse();
            assertThat(adviser.generate(1,text)).isSameAs(ListingDraft.LOCAL);
            assertThat(adviser.generate(2,new ListingDraft.ListingInput("","润色",true,true,"not-image"))).isSameAs(ListingDraft.LOCAL);
        } finally { server.stop(0); }
    }
}
