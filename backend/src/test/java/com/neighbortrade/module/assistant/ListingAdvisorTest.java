package com.neighbortrade.module.assistant;

import com.neighbortrade.module.assistant.AssistantConversation.*;
import com.neighbortrade.module.assistant.ListingAdvisor.Request;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ListingAdvisorTest {
    private final Request request = new Request("键盘",true);
    private final AssistantModelClient client = mock(AssistantModelClient.class);
    private final ListingAdvisor advisor = new ListingAdvisor(client,10);
    private static final Reply good = new Reply("{\"topic\":\"接口\"}",false);

    ListingAdvisorTest() {
        when(client.mode()).thenReturn(ModelMode.REMOTE);
    }

    @Test void failClosed() {
        for(String data: List.of("garbage","{}","null","{\"categoryId\":0}","{\"amount\":1e309}",
            "{\"topic\":\"接口\",\"do\":\"publish\"}","{\"topic\":\"尺寸\"} extra","{\"topic\":\"接口\",\"topic\":\"尺寸\"}")) {
            when(client.complete(anyList(),eq(4500),eq(48))).thenReturn(new Reply(data,false));
            assertThat(new ListingAdvisor(client,1).run(1,request).source()).isEqualTo("RULE");
        }
        when(client.complete(anyList(),eq(4500),eq(48))).thenReturn(new Reply(good.answer(),true));
        assertThat(advisor.run(1,request).topic()).isEmpty();
    }

    @Test void permissionAndLimits() {
        for(Request r:List.of(new Request(null,true),new Request("键盘",false),new Request("键盘及地址",true)))
            assertThat(advisor.run(2,r).source()).isEqualTo("RULE");
        assertThat(new ListingAdvisor(client,0).run(2,request).source()).isEqualTo("RULE");
        when(client.mode()).thenReturn(ModelMode.DISABLED);
        assertThat(advisor.run(2,request).topic()).isEmpty();
        when(client.mode()).thenReturn(ModelMode.REMOTE);
        when(client.complete(anyList(),eq(4500),eq(48))).thenReturn(good);
        var a=new ListingAdvisor(client,3);
        assertThat(a.run(1,request).topic()).isEqualTo("接口");
        assertThat(a.run(1,request).source()).isEqualTo("REMOTE");
        assertThat(a.run(1,request).source()).isEqualTo("RULE");
        assertThat(a.run(2,request).topic()).isEqualTo("接口");
        assertThat(a.run(3,request).topic()).isEmpty();
        verify(client,times(3)).complete(argThat(l->l.size()==2 && l.get(1).content().equals("键盘")),eq(4500),eq(48));
    }

    @Test void circuit() {
        when(client.complete(anyList(),eq(4500),eq(48))).thenThrow(new RuntimeException("timeout"));
        for(int i=1;i<=4;i++) assertThat(advisor.run(i,request).source()).isEqualTo("RULE");
        verify(client,times(3)).complete(anyList(),anyInt(),anyInt());
    }

    @Test void parallel() throws Exception {
        var entered=new CountDownLatch(2);
        var release=new CountDownLatch(1);
        when(client.complete(anyList(),anyInt(),anyInt())).thenAnswer(i->{
            entered.countDown();release.await(5,TimeUnit.SECONDS);return good;
        });
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->advisor.run(1,request));
            var b=pool.submit(()->advisor.run(1,request));
            assertThat(entered.await(4,TimeUnit.SECONDS)).isTrue();
            assertThat(advisor.run(2,request).topic()).isEmpty();
            release.countDown();
            assertThat(a.get().topic()).isEqualTo(b.get().topic()).isEqualTo("接口");
        } finally {release.countDown();pool.shutdownNow();}
    }
}
