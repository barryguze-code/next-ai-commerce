package com.nextaicommerce.platform.orders;

import com.nextaicommerce.platform.profit.*;
import com.nextaicommerce.platform.shopify.ShopifyOrderReadRepository;
import java.util.*;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Explicit store-local hourly read. No provider calls, writes, currency conversion or inferred purchase hours. */
@Service
public class OrderSummaryHourlyService {
 public record Hour(int hour,boolean available,long elapsedMinutes,long durationMinutes,List<String> offsets,long orders,long units,List<OrderSummaryService.Money> sales,List<OrderSummaryService.Profit> profit){}
 public record Day(LocalDate date,OrderSummaryService.Volume volume,List<OrderSummaryService.Profit> profit,List<Hour> hours,long unplacedOrders){}
 public record Result(UUID account,UUID store,String provider,String timezone,String comparisonKey,Instant asOf,Day today,Day comparison,String comparisonUnavailable){}
 private record Row(ShopifyOrderReadRepository.SummaryOrder order,boolean placed){}
 private final JdbcTemplate jdbc;private final ShopifyOrderReadRepository shopify;private final ProfitRepository amazonProfit;private final ShopifyOrderProfitRepository shopifyProfit;
 @org.springframework.beans.factory.annotation.Autowired private OrderSummaryReadCache historyCache;
 public OrderSummaryHourlyService(JdbcTemplate j,ShopifyOrderReadRepository s,ProfitRepository a,ShopifyOrderProfitRepository p){jdbc=j;shopify=s;amazonProfit=a;shopifyProfit=p;}
 @Transactional(readOnly=true,timeout=60)
 public Result read(UUID tenant,UUID store,String provider,String timezone,String comparison){
  ZoneId zone=ZoneId.of(timezone);Instant now=Instant.now();LocalDate today=now.atZone(zone).toLocalDate(),other=null;String unavailable=null;
  switch(comparison){case "today"->{}case "yesterday"->other=today.minusDays(1);case "last-week"->other=today.minusDays(7);case "last-year"->{if(today.getMonthValue()==2&&today.getDayOfMonth()==29&&!java.time.Year.isLeap(today.getYear()-1))unavailable="No matching calendar date last year.";else other=today.minusYears(1);}default->throw new IllegalArgumentException("Choose a supported hourly comparison.");}
  jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
  Day current=day(tenant,store,provider,zone,today,now);Day previous=null;if(other!=null)try{final LocalDate date=other;previous=historyCache.get(tenant,store,provider,timezone,date,"hourly-history",()->day(tenant,store,provider,zone,date,now));}catch(IllegalArgumentException invalid){unavailable=invalid.getMessage();}
  if(previous!=null&&previous.volume().orders()==0)unavailable="No recorded orders for "+previous.date().format(java.time.format.DateTimeFormatter.ofPattern("MM/dd/yy"))+".";
  else if(previous!=null&&previous.unplacedOrders()==previous.volume().orders())unavailable="Comparison purchase hours are unverified.";
  return new Result(tenant,store,provider,timezone,comparison,now,current,previous,unavailable);
 }
 private Day day(UUID tenant,UUID store,String provider,ZoneId zone,LocalDate date,Instant now){
  Instant start=date.atStartOfDay(zone).toInstant(),end=date.plusDays(1).atStartOfDay(zone).toInstant(),until=end.isAfter(now)?now:end;List<Row> rows;
  if("AMAZON".equals(provider)){
   rows=jdbc.query("""
    SELECT o.amazon_order_id,o.purchase_date,o.currency,sum(i.quantity_ordered) units,
      count(*) FILTER(WHERE i.item_price IS NULL OR i.currency IS DISTINCT FROM o.currency) pending,
      sum(coalesce(i.item_price,0)-coalesce(i.promotion_discount,0)+CASE WHEN upper(coalesce(o.fulfillment_channel,'')) IN ('AFN','AMAZON') THEN 0 ELSE greatest(coalesce(i.shipping_price,0)-coalesce(i.shipping_discount,0),0) END) sales
    FROM amazon_orders o JOIN amazon_order_items i ON i.tenant_id=o.tenant_id AND i.marketplace_connection_id=o.marketplace_connection_id AND i.amazon_order_id=o.amazon_order_id
    WHERE o.tenant_id=? AND o.marketplace_connection_id=?
      AND coalesce(o.purchase_marketplace_date,(o.purchase_date AT TIME ZONE ?)::date)=?
      AND (o.purchase_date IS NULL OR o.purchase_date<?)
      AND o.fulfillment_state<>'CANCELLED' AND regexp_replace(upper(trim(coalesce(o.order_status,''))),'[^A-Z]','','g') NOT IN ('CANCELLED','CANCELED')
    GROUP BY o.id ORDER BY o.id LIMIT 10001
    """,(r,n)->{Instant at=r.getTimestamp(2)==null?null:r.getTimestamp(2).toInstant();var local=at==null?null:at.atZone(zone);boolean placed=local!=null&&local.toLocalDate().equals(date)&&!local.toLocalTime().equals(LocalTime.MIDNIGHT);return new Row(new ShopifyOrderReadRepository.SummaryOrder(r.getString(1),at==null?start:at,r.getString(3),false,false,r.getLong(5)==0,r.getLong(4),r.getBigDecimal(6),r.getLong(5)),placed);},tenant,store,zone.getId(),date,java.sql.Timestamp.from(until));
  }else if("SHOPIFY".equals(provider)){
   var raw=shopify.summaryOrders(tenant,store,"ALL","",start,until,10001);if(raw.size()>10000)throw new IllegalArgumentException("This day has more than 10,000 orders; hourly comparison is unavailable.");
   rows=raw.stream().filter(r->r.created().isBefore(until)&&!r.cancelled()&&!r.test()).map(r->new Row(r,true)).toList();
  }else throw new IllegalArgumentException("Unsupported order provider.");
  if(rows.size()>10000)throw new IllegalArgumentException("This day has more than 10,000 orders; hourly comparison is unavailable.");
  rows=rows.stream().map(row->{var r=row.order();return r.currency()==null||r.currency().isBlank()?new Row(new ShopifyOrderReadRepository.SummaryOrder(r.id(),r.created(),"UNKNOWN",false,false,false,r.units(),null,Math.max(1,r.pendingSales())),row.placed()):row;}).toList();
  var values=rows.stream().map(Row::order).toList();var views=new HashMap<String,ProfitRepository.View>();var keys=values.stream().filter(r->!"UNKNOWN".equals(r.currency())).map(ShopifyOrderReadRepository.SummaryOrder::id).toList();
  for(int i=0;i<keys.size();i+=100){var batch=keys.subList(i,Math.min(i+100,keys.size()));views.putAll("AMAZON".equals(provider)?amazonProfit.orders(tenant,store,batch):shopifyProfit.orders(tenant,store,batch));}
  // Walk real instants, not assumed 60-minute wall hours: handles skipped/repeated half-hours too.
  long[] durationSeconds=new long[24],elapsedSeconds=new long[24];var hourOffsets=new ArrayList<Set<String>>();for(int h=0;h<24;h++)hourOffsets.add(new LinkedHashSet<>());
  for(Instant cursor=start;cursor.isBefore(end);){Instant next=cursor.plusSeconds(60);if(next.isAfter(end))next=end;var local=cursor.atZone(zone);int hour=local.getHour();durationSeconds[hour]+=Duration.between(cursor,next).getSeconds();hourOffsets.get(hour).add(local.getOffset().toString());Instant clipped=next.isBefore(until)?next:until;if(clipped.isAfter(cursor))elapsedSeconds[hour]+=Duration.between(cursor,clipped).getSeconds();cursor=next;}
  var hours=new ArrayList<Hour>();for(int h=0;h<24;h++){final int hour=h;var bucket=rows.stream().filter(r->r.placed()&&r.order().created().atZone(zone).getHour()==hour).map(Row::order).toList();var volume=OrderSummaryService.volume(bucket);hours.add(new Hour(h,elapsedSeconds[h]>0,elapsedSeconds[h]/60,durationSeconds[h]/60,List.copyOf(hourOffsets.get(h)),volume.orders(),volume.units(),volume.sales(),OrderSummaryService.profit(bucket,views)));}

  return new Day(date,OrderSummaryService.volume(values),OrderSummaryService.profit(values,views),List.copyOf(hours),rows.stream().filter(r->!r.placed()).count());
 }
}
