package com.nextaicommerce.platform.orders;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.nextaicommerce.platform.config.PlatformReadCache;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Disposable financial display projections; authorization and Today are never cached here. */
@Component
public class OrderSummaryReadCache {
    private record Key(UUID tenant, UUID store, String provider, String timezone,
                       LocalDate day, String selection, long generation) {}
    private final PlatformReadCache changes;
    private final Cache<Key,Object> cache;

    @org.springframework.beans.factory.annotation.Autowired
    public OrderSummaryReadCache(PlatformReadCache changes){this(changes,Ticker.systemTicker());}
    OrderSummaryReadCache(PlatformReadCache changes,Ticker ticker){
        this.changes=changes;
        cache=Caffeine.newBuilder().maximumSize(256).expireAfterWrite(Duration.ofHours(1))
            .ticker(ticker).build();
    }
    @SuppressWarnings("unchecked")
    public <T> T get(UUID tenant,UUID store,String provider,String timezone,LocalDate day,
                     String selection,Supplier<T> loader){
        Objects.requireNonNull(tenant);Objects.requireNonNull(store);Objects.requireNonNull(day);
        if(!changes.enabled()||(TransactionSynchronizationManager.isActualTransactionActive()
            &&!TransactionSynchronizationManager.isCurrentTransactionReadOnly()))return loader.get();
        // Commit generations prevent an older in-flight loader becoming a future cache hit.
        var key=new Key(tenant,store,provider,timezone,day,selection,changes.generation());
        return (T)cache.get(key,ignored->loader.get());
    }
}
