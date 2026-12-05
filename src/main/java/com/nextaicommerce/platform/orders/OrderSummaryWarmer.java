package com.nextaicommerce.platform.orders;

import jakarta.annotation.PreDestroy;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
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
        Instant seen,next=Instant.EPOCH;boolean authorized,retrying;String timezone;LocalDate day;
        Registration(Instant seen,boolean authorized){this.seen=seen;this.authorized=authorized;}
    }
    private final LinkedHashMap<Scope,Registration> scopes=new LinkedHashMap<>(32,.75f,false);
    private final Set<Scope> queued=new HashSet<>();
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(8),task->{var thread=new Thread(task,"orders-summary-preparation");thread.setDaemon(true);return thread;},new ThreadPoolExecutor.AbortPolicy());
    private final JdbcTemplate jdbc;private final TransactionTemplate reads;
    private final OrderSummaryReadCache cache;private final OrderSummaryChartService charts;
    private final boolean shopifyEnabled,schedulingEnabled,localManual;
    public OrderSummaryWarmer(JdbcTemplate jdbc,PlatformTransactionManager manager,OrderSummaryReadCache cache,
            OrderSummaryChartService charts,@Value("${app.shopify.orders.enabled:false}")boolean shopifyEnabled,
            @Value("${app.scheduling.enabled:true}")boolean schedulingEnabled,
            @Value("${app.local.manual-sync-only:false}")boolean localManual){
        this.jdbc=jdbc;this.cache=cache;this.charts=charts;this.shopifyEnabled=shopifyEnabled;
        this.schedulingEnabled=schedulingEnabled;this.localManual=localManual;
        reads=new TransactionTemplate(manager);reads.setReadOnly(true);reads.setTimeout(10);
    }
    /** Called only after the normal workspace model has established this selected store's access. */
    public void register(UUID tenant,UUID store,String provider){register(tenant,store,provider,true);}
    private void register(UUID tenant,UUID store,String provider,boolean authorized){
        if(!cache.periodCachingEnabled()||tenant==null||store==null||!supported(provider))return;
        var scope=new Scope(tenant,store,provider);var now=Instant.now();
        synchronized(scopes){
            var entry=scopes.get(scope);
            if(entry==null){
                if(scopes.size()>=MAX_SCOPES){
                    Scope oldest=scopes.entrySet().stream().filter(e->!e.getValue().authorized).map(Map.Entry::getKey).findFirst().orElse(null);
                    if(oldest==null&&!authorized)return;
                    scopes.remove(oldest==null?scopes.keySet().iterator().next():oldest);
                }
                entry=new Registration(now,authorized);scopes.put(scope,entry);
            }else{entry.seen=now;entry.authorized|=authorized;if(authorized){scopes.remove(scope);scopes.put(scope,entry);}}
        }
        enqueue(scope);
    }
    private boolean supported(String provider){return "AMAZON".equals(provider)||shopifyEnabled&&"SHOPIFY".equals(provider);}
    @EventListener(ApplicationReadyEvent.class)
    public void bootstrap(){
        if(!schedulingEnabled||localManual||!cache.periodCachingEnabled())return;
        try{worker.execute(()->{
            try{
                List<UUID> tenants=reads.execute(s->jdbc.queryForList("SELECT id FROM tenants WHERE status='ACTIVE' ORDER BY id LIMIT 32",UUID.class));
                int count=0;
                for(UUID tenant:Objects.requireNonNull(tenants)){
                    int remaining=MAX_SCOPES-count;if(remaining==0||Thread.currentThread().isInterrupted())break;
                    var stores=reads.execute(s->{context(tenant);return jdbc.query("SELECT id,channel FROM marketplace_connections WHERE tenant_id=? AND status='ACTIVE' AND (channel='AMAZON' OR (? AND channel='SHOPIFY')) ORDER BY id LIMIT ?",(r,n)->new Scope(tenant,r.getObject(1,UUID.class),r.getString(2)),tenant,shopifyEnabled,remaining);});
                    for(var scope:Objects.requireNonNull(stores))if(supported(scope.provider())){register(scope.tenant(),scope.store(),scope.provider(),false);count++;}
                }
                log.info("Orders summary bootstrap registered {} bounded store scopes",count);
            }catch(RuntimeException failure){log.warn("Orders summary bootstrap failed: {}",failure.getClass().getSimpleName());}
        });}catch(RejectedExecutionException ignored){/* Existing authorized navigation still registers scopes. */}
    }
    /** Scheduler only admits finite work; financial reads never occupy its shared thread. */
    @Scheduled(initialDelay=30000,fixedDelay=30000)
    public void tick(){
        if(!cache.periodCachingEnabled())return;
        List<Scope> active;var now=Instant.now();
        synchronized(scopes){
            scopes.entrySet().removeIf(e->e.getValue().seen.plus(Duration.ofHours(2)).isBefore(now));
            active=scopes.entrySet().stream().sorted(Comparator.comparing((Map.Entry<Scope,Registration> e)->!e.getValue().authorized)).map(Map.Entry::getKey).toList();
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
        synchronized(scopes){if(!scopes.containsKey(scope))return;}
        if(!cache.periodCachingEnabled()||Thread.currentThread().isInterrupted())return;
        int refreshed=0,reused=0,failed=0;
        try{
            Connection connection=reads.execute(s->{context(scope.tenant());return jdbc.query("SELECT c.channel,c.reporting_timezone FROM marketplace_connections c JOIN tenants t ON t.id=c.tenant_id WHERE c.tenant_id=? AND c.id=? AND c.status='ACTIVE' AND t.status='ACTIVE'",(r,n)->new Connection(r.getString(1),r.getString(2)),scope.tenant(),scope.store()).stream().findFirst().orElse(null);});
            if(connection==null||!scope.provider().equals(connection.provider())||!supported(connection.provider())){synchronized(scopes){scopes.remove(scope);}return;}
            String timezone;try{timezone=ZoneId.of(connection.timezone()).getId();}catch(RuntimeException invalid){timezone="UTC";}
            final String zone=timezone;LocalDate day=LocalDate.now(ZoneId.of(zone));
            for(String range:RANGES){
                if(Thread.currentThread().isInterrupted())break;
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
