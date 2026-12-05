package com.nextaicommerce.platform.orders;

import jakarta.annotation.PreDestroy;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Bounded, DB-only preparation. No user/session authority or marketplace clients enter this worker. */
@Component
public class OrderSummaryWarmer {
    private static final Logger log=LoggerFactory.getLogger(OrderSummaryWarmer.class);
    private static final int MAX_SCOPES=32;
    private static final List<String> RANGES=List.of("30d","7d","this-month","last-month");
    private record Scope(UUID tenant,UUID store,String provider) {}
    private record Connection(String provider,String timezone) {}
    private static final class Registration {
        final Map<String,Instant> ranges=new LinkedHashMap<>();
        Instant next=Instant.EPOCH;boolean retrying;String timezone;LocalDate day;
    }
    private final LinkedHashMap<Scope,Registration> scopes=new LinkedHashMap<>(32,.75f,false);
    private final Set<Scope> queued=new HashSet<>();
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(8),task->{var thread=new Thread(task,"orders-summary-preparation");thread.setDaemon(true);return thread;},new ThreadPoolExecutor.AbortPolicy());
    private final JdbcTemplate jdbc;private final TransactionTemplate reads;
    private final OrderSummaryReadCache cache;private final OrderSummaryChartService charts;
    private final boolean shopifyEnabled;
    public OrderSummaryWarmer(JdbcTemplate jdbc,PlatformTransactionManager manager,OrderSummaryReadCache cache,
            OrderSummaryChartService charts,@Value("${app.shopify.orders.enabled:false}")boolean shopifyEnabled,
            @Value("${app.scheduling.enabled:true}")boolean schedulingEnabled,
            @Value("${app.local.manual-sync-only:false}")boolean localManual){
        this.jdbc=jdbc;this.cache=cache;this.charts=charts;this.shopifyEnabled=shopifyEnabled;
        // Retain constructor compatibility; scheduling remains governed by the existing processor.
        reads=new TransactionTemplate(manager);reads.setReadOnly(true);reads.setTimeout(10);
    }
    /** Record only a period successfully served after the normal HTTP authorization/session checks.
     * Registration is metadata-only; its cold calculation has already completed on demand. */
    public void register(UUID tenant,UUID store,String provider,String range){
        if(!cache.periodCachingEnabled()||tenant==null||store==null||!supported(provider)||!RANGES.contains(range))return;
        var scope=new Scope(tenant,store,provider);var now=Instant.now();
        synchronized(scopes){
            var entry=scopes.remove(scope);
            if(entry==null){
                if(scopes.size()>=MAX_SCOPES)scopes.remove(scopes.keySet().iterator().next());
                entry=new Registration();entry.next=now.plusSeconds(60);
            }
            entry.ranges.put(range,now);scopes.put(scope,entry);
        }
    }
    private boolean supported(String provider){return "AMAZON".equals(provider)||shopifyEnabled&&"SHOPIFY".equals(provider);}
    private void expire(Instant now){
        scopes.values().forEach(entry->entry.ranges.entrySet().removeIf(range->!range.getValue().plus(Duration.ofHours(2)).isAfter(now)));
        scopes.entrySet().removeIf(entry->entry.getValue().ranges.isEmpty());
    }
    /** Scheduler only admits finite work; financial reads never occupy its shared thread. */
    @Scheduled(initialDelay=30000,fixedDelay=30000)
    public void tick(){
        if(!cache.periodCachingEnabled())return;
        List<Scope> active;var now=Instant.now();
        synchronized(scopes){
            expire(now);active=List.copyOf(scopes.keySet());
        }
        for(var scope:active)enqueue(scope);
    }
    private void enqueue(Scope scope){
        synchronized(scopes){
            var entry=scopes.get(scope);if(entry==null||queued.contains(scope)||worker.isShutdown())return;
            boolean newDay=entry.timezone!=null&&!LocalDate.now(ZoneId.of(entry.timezone)).equals(entry.day);
            if(Instant.now().isBefore(entry.next)&&(!newDay||entry.retrying))return;
            queued.add(scope);
        }
        try{worker.execute(()->{try{prepare(scope);}finally{synchronized(scopes){queued.remove(scope);}}});}
        catch(RejectedExecutionException full){synchronized(scopes){queued.remove(scope);}}
    }
    private void context(UUID tenant){jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());}
    private void prepare(Scope scope){
        List<String> activeRanges;
        synchronized(scopes){expire(Instant.now());var entry=scopes.get(scope);if(entry==null)return;activeRanges=List.copyOf(entry.ranges.keySet());}
        if(!cache.periodCachingEnabled()||Thread.currentThread().isInterrupted())return;
        int refreshed=0,reused=0,failed=0;
        try{
            Connection connection=reads.execute(s->{context(scope.tenant());return jdbc.query("SELECT c.channel,c.reporting_timezone FROM marketplace_connections c JOIN tenants t ON t.id=c.tenant_id WHERE c.tenant_id=? AND c.id=? AND c.status='ACTIVE' AND t.status='ACTIVE'",(r,n)->new Connection(r.getString(1),r.getString(2)),scope.tenant(),scope.store()).stream().findFirst().orElse(null);});
            if(connection==null||!scope.provider().equals(connection.provider())||!supported(connection.provider())){synchronized(scopes){scopes.remove(scope);}return;}
            String timezone;try{timezone=ZoneId.of(connection.timezone()).getId();}catch(RuntimeException invalid){timezone="UTC";}
            final String zone=timezone;LocalDate day=LocalDate.now(ZoneId.of(zone));
            for(String range:activeRanges){
                if(Thread.currentThread().isInterrupted())break;
                synchronized(scopes){var entry=scopes.get(scope);var used=entry==null?null:entry.ranges.get(range);if(used==null||!used.plus(Duration.ofHours(2)).isAfter(Instant.now()))continue;}
                try{
                    var snapshot=cache.preparePeriod(scope.tenant(),scope.store(),scope.provider(),zone,day,"period:"+range,
                        ()->charts.read(scope.tenant(),scope.store(),scope.provider(),zone,range,day));
                    if("hit".equals(snapshot.state()))reused++;else refreshed++;
                }catch(RuntimeException failure){failed++;log.warn("Orders summary preparation failed tenant={} store={} range={} cause={}",scope.tenant(),scope.store(),range,failure.getClass().getSimpleName());}
            }
            synchronized(scopes){var entry=scopes.get(scope);if(entry!=null){entry.timezone=zone;entry.day=day;entry.retrying=failed>0;entry.next=Instant.now().plusSeconds(60);}}
        }catch(RuntimeException failure){failed++;synchronized(scopes){var entry=scopes.get(scope);if(entry!=null){entry.retrying=true;entry.next=Instant.now().plusSeconds(60);}}log.warn("Orders summary scope check failed tenant={} store={} cause={}",scope.tenant(),scope.store(),failure.getClass().getSimpleName());}
        if(refreshed>0||failed>0)log.info("Orders summary preparation tenant={} store={} refreshed={} reused={} failed={}",scope.tenant(),scope.store(),refreshed,reused,failed);
    }
    @PreDestroy public void stop(){worker.shutdownNow();}
}
