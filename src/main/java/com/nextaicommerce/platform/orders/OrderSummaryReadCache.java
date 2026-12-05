package com.nextaicommerce.platform.orders;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.nextaicommerce.platform.config.PlatformReadCache;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Instant;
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
    private record PeriodKey(UUID tenant, UUID store, String provider, String timezone,
                             LocalDate day, String selection) {}
    private record Snapshot(Object value,UUID token,Instant completedAt,long generation,long createdNanos) {}
    public record Period<T>(T value,UUID token,Instant completedAt,boolean stale,String state) {}
    private final PlatformReadCache changes;
    private final Cache<Object,Object> cache;
    private final Ticker ticker;

    @org.springframework.beans.factory.annotation.Autowired
    public OrderSummaryReadCache(PlatformReadCache changes){this(changes,Ticker.systemTicker());}
    OrderSummaryReadCache(PlatformReadCache changes,Ticker ticker){
        this.changes=changes;
        this.ticker=ticker;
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

    /** Retain a dated display snapshot across commits, then coalesce one requested refresh.
     * Completed-day snapshots refresh by age, not unrelated transaction generations.
     * Callers authorize each read and must not use this projection for business validation. */
    @SuppressWarnings("unchecked")
    public <T> Period<T> getPeriod(UUID tenant,UUID store,String provider,String timezone,
            LocalDate day,String selection,UUID refreshAfter,Supplier<T> loader){
        Objects.requireNonNull(tenant);Objects.requireNonNull(store);Objects.requireNonNull(day);
        if(!changes.enabled()||(TransactionSynchronizationManager.isActualTransactionActive()
            &&!TransactionSynchronizationManager.isCurrentTransactionReadOnly())){
            var value=load(loader);return new Period<>((T)value.value(),value.token(),value.completedAt(),false,"bypass");
        }
        var key=new PeriodKey(tenant,store,provider,timezone,day,selection);
        if(refreshAfter==null){
            var hit=(Snapshot)cache.getIfPresent(key);
            if(valid(hit))return period(hit,"hit");
        }
        var loaded=new java.util.concurrent.atomic.AtomicBoolean();
        // Caffeine serializes this key's loader. Readers can still obtain its prior value.
        // A refresh whose token was already replaced reuses that newer snapshot.
        var value=(Snapshot)cache.asMap().compute(key,(ignored,prior)->{
            var old=(Snapshot)prior;
            if(valid(old)&&(refreshAfter==null||!old.token().equals(refreshAfter)))return old;
            var fresh=load(loader);loaded.set(true);return fresh;
        });
        return period(value,loaded.get()?(refreshAfter==null?"miss":"refresh"):"hit");
    }
    public boolean periodCachingEnabled(){return changes.enabled();}
    /** DB-only preparers share exactly the same key, TTL, coalescing and failure semantics. */
    public <T> Period<T> preparePeriod(UUID tenant,UUID store,String provider,String timezone,
            LocalDate day,String selection,Supplier<T> loader){
        Period<T> snapshot=getPeriod(tenant,store,provider,timezone,day,selection,null,loader);
        return snapshot.stale()?getPeriod(tenant,store,provider,timezone,day,selection,snapshot.token(),loader):snapshot;
    }
    private boolean valid(Snapshot snapshot){
        return snapshot!=null&&ticker.read()-snapshot.createdNanos()<Duration.ofHours(1).toNanos();
    }
    private Snapshot load(Supplier<?> loader){
        long generation=changes.generation(); // Capture before calculation, never after it.
        Object value=Objects.requireNonNull(loader.get(),"Snapshot calculation returned no value");
        return new Snapshot(value,UUID.randomUUID(),Instant.now(),generation,ticker.read());
    }
    @SuppressWarnings("unchecked")
    private <T> Period<T> period(Snapshot value,String state){
        return new Period<>((T)value.value(),value.token(),value.completedAt(),
            ticker.read()-value.createdNanos()>=Duration.ofMinutes(50).toNanos(),state);
    }
}
