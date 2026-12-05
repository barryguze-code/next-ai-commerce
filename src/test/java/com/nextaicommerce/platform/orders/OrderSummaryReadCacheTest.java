package com.nextaicommerce.platform.orders;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.nextaicommerce.platform.config.PlatformReadCache;
import java.time.*;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class OrderSummaryReadCacheTest {
    @Test void anOldInflightResultCannotSurviveACommit() throws Exception {
        var changes=mock(PlatformReadCache.class);when(changes.enabled()).thenReturn(true);
        var generation=new AtomicLong();when(changes.generation()).thenAnswer(i->generation.get());
        var cache=new OrderSummaryReadCache(changes);var tenant=UUID.randomUUID();var store=UUID.randomUUID();var day=LocalDate.of(2026,12,4);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var calls=new AtomicInteger();
        try(var executor=Executors.newFixedThreadPool(2)){
            var first=executor.submit(()->cache.get(tenant,store,"AMAZON","UTC",day,"period",()->{
                calls.incrementAndGet();entered.countDown();
                try{if(!release.await(5,TimeUnit.SECONDS))throw new IllegalStateException("timeout");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                return "old";
            }));
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            generation.incrementAndGet();
            assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"period",()->"current")).isEqualTo("current");
            release.countDown();assertThat(first.get(5,TimeUnit.SECONDS)).isEqualTo("old");
            assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"period",()->"wrong")).isEqualTo("current");
            assertThat(calls).hasValue(1);
        }
    }
    @Test void isolatesEveryFinancialScopeAndExpiresAfterAnHour(){
        var changes=mock(PlatformReadCache.class);when(changes.enabled()).thenReturn(true);
        var time=new AtomicLong();var cache=new OrderSummaryReadCache(changes,time::get);
        var tenant=UUID.randomUUID();var store=UUID.randomUUID();var day=LocalDate.of(2026,12,4);
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"period:30d",()->"first")).isEqualTo("first");
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"period:30d",()->"unused")).isEqualTo("first");
        assertThat(cache.get(UUID.randomUUID(),store,"AMAZON","UTC",day,"period:30d",()->"tenant")).isEqualTo("tenant");
        assertThat(cache.get(tenant,UUID.randomUUID(),"AMAZON","UTC",day,"period:30d",()->"store")).isEqualTo("store");
        assertThat(cache.get(tenant,store,"SHOPIFY","UTC",day,"period:30d",()->"provider")).isEqualTo("provider");
        assertThat(cache.get(tenant,store,"AMAZON","US/Pacific",day,"period:30d",()->"zone")).isEqualTo("zone");
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day.plusDays(1),"period:30d",()->"day")).isEqualTo("day");
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"period:7d",()->"range")).isEqualTo("range");
        time.set(Duration.ofHours(1).plusSeconds(1).toNanos());
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"period:30d",()->"expired")).isEqualTo("expired");
    }
    @Test void commitInvalidatesAndFailuresOrWriteTransactionsAreNeverCached(){
        var changes=mock(PlatformReadCache.class);when(changes.enabled()).thenReturn(true);
        var generation=new AtomicLong();when(changes.generation()).thenAnswer(i->generation.get());
        var cache=new OrderSummaryReadCache(changes);var tenant=UUID.randomUUID();var store=UUID.randomUUID();var day=LocalDate.of(2026,12,4);
        assertThatThrownBy(()->cache.get(tenant,store,"AMAZON","UTC",day,"history",()->{throw new IllegalStateException();})).isInstanceOf(IllegalStateException.class);
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"history",()->"old")).isEqualTo("old");
        generation.incrementAndGet();
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"history",()->"new")).isEqualTo("new");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try{assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"history",()->"write")).isEqualTo("write");}
        finally{TransactionSynchronizationManager.clear();}
        when(changes.enabled()).thenReturn(false);
        assertThat(cache.get(tenant,store,"AMAZON","UTC",day,"history",()->"disabled")).isEqualTo("disabled");
    }
}
