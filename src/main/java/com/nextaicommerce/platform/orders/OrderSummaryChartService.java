package com.nextaicommerce.platform.orders;

import com.nextaicommerce.platform.profit.*;
import com.nextaicommerce.platform.shopify.ShopifyOrderReadRepository;
import java.util.*;import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Explicit range read only: calendar-day buckets, existing estimates, no provider calls or FX. */
@Service
public class OrderSummaryChartService {
 public record Point(LocalDate date,long orders,long units,List<OrderSummaryService.Money> sales,List<OrderSummaryService.Profit> profit){}
 public record Result(UUID account,UUID store,String provider,String range,String timezone,LocalDate start,LocalDate end,List<Point> days,OrderSummaryService.Volume volume,List<OrderSummaryService.Profit> profit,String basis){}
 private final JdbcTemplate jdbc;private final ShopifyOrderReadRepository shopify;private final ProfitRepository amazonProfit;private final ShopifyOrderProfitRepository shopifyProfit;
 public OrderSummaryChartService(JdbcTemplate j,ShopifyOrderReadRepository s,ProfitRepository a,ShopifyOrderProfitRepository p){jdbc=j;shopify=s;amazonProfit=a;shopifyProfit=p;}
 @Transactional(readOnly=true,timeout=60)
 public Result read(UUID tenant,UUID store,String provider,String timezone,String range){
  return read(tenant,store,provider,timezone,range,LocalDate.now(ZoneId.of(timezone)));
 }
 @Transactional(readOnly=true,timeout=60)
 public Result read(UUID tenant,UUID store,String provider,String timezone,String range,LocalDate today){
  ZoneId zone=ZoneId.of(timezone);Objects.requireNonNull(today);LocalDate end=today,start=switch(range){case "7d"->today.minusDays(7);case "30d"->today.minusDays(30);case "this-month"->today.withDayOfMonth(1);case "last-month"->today.withDayOfMonth(1).minusMonths(1);default->throw new IllegalArgumentException("Choose a supported date range.");};
  if(range.equals("last-month"))end=today.withDayOfMonth(1);
  jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
  List<ShopifyOrderReadRepository.SummaryOrder> rows;
  if("SHOPIFY".equals(provider)){
   Instant until=end.atStartOfDay(zone).toInstant();rows=shopify.summaryOrders(tenant,store,"ALL","",start.atStartOfDay(zone).toInstant()).stream().filter(r->r.created().isBefore(until)&&!r.test()&&!r.cancelled()).toList();
  }else if("AMAZON".equals(provider)){
   rows=jdbc.query("""
    SELECT o.amazon_order_id,coalesce(o.purchase_marketplace_date,(o.purchase_date AT TIME ZONE ?)::date) AS sales_day,
      o.currency,sum(i.quantity_ordered) units,count(*) FILTER(WHERE i.item_price IS NULL OR i.currency IS DISTINCT FROM o.currency) pending,
      sum(coalesce(i.item_price,0)-coalesce(i.promotion_discount,0)+CASE WHEN upper(coalesce(o.fulfillment_channel,'')) IN ('AFN','AMAZON') THEN 0 ELSE greatest(coalesce(i.shipping_price,0)-coalesce(i.shipping_discount,0),0) END) sales
    FROM amazon_orders o JOIN amazon_order_items i ON i.tenant_id=o.tenant_id AND i.marketplace_connection_id=o.marketplace_connection_id AND i.amazon_order_id=o.amazon_order_id
    WHERE o.tenant_id=? AND o.marketplace_connection_id=?
      AND coalesce(o.purchase_marketplace_date,(o.purchase_date AT TIME ZONE ?)::date)>=?
      AND coalesce(o.purchase_marketplace_date,(o.purchase_date AT TIME ZONE ?)::date)<?
      AND o.fulfillment_state<>'CANCELLED' AND regexp_replace(upper(trim(coalesce(o.order_status,''))),'[^A-Z]','','g') NOT IN ('CANCELLED','CANCELED')
    GROUP BY o.id,sales_day ORDER BY sales_day,o.id
    """,(r,n)->new ShopifyOrderReadRepository.SummaryOrder(r.getString(1),r.getObject(2,LocalDate.class).atStartOfDay(zone).toInstant(),r.getString(3),false,false,r.getLong(5)==0,r.getLong(4),r.getBigDecimal(6),r.getLong(5)),timezone,tenant,store,timezone,start,timezone,end);
  }else throw new IllegalArgumentException("Unsupported order provider.");
  // Missing source currency is unresolved evidence, not a reason to discard the entire period.
  // UNKNOWN is an explicit non-currency bucket: no amount, conversion or profit is attributed to it.
  rows=rows.stream().map(r->r.currency()==null||r.currency().isBlank()
    ?new ShopifyOrderReadRepository.SummaryOrder(r.id(),r.created(),"UNKNOWN",r.cancelled(),r.test(),false,r.units(),null,Math.max(1,r.pendingSales())):r).toList();
  // Bound one explicit financial read; never silently truncate a large cohort.
  if(rows.size()>10000)throw new IllegalArgumentException("This period has more than 10,000 orders. Choose a shorter range.");
  var views=new HashMap<String,ProfitRepository.View>();var keys=rows.stream().filter(r->!"UNKNOWN".equals(r.currency())).map(ShopifyOrderReadRepository.SummaryOrder::id).toList();
  for(int i=0;i<keys.size();i+=100){var batch=keys.subList(i,Math.min(i+100,keys.size()));views.putAll("AMAZON".equals(provider)?amazonProfit.orders(tenant,store,batch):shopifyProfit.orders(tenant,store,batch));}
  var grouped=new HashMap<LocalDate,List<ShopifyOrderReadRepository.SummaryOrder>>();for(var row:rows)grouped.computeIfAbsent(LocalDate.ofInstant(row.created(),zone),k->new ArrayList<>()).add(row);
  var days=new ArrayList<Point>();for(LocalDate day=start;day.isBefore(end);day=day.plusDays(1)){var values=grouped.getOrDefault(day,List.of());var volume=OrderSummaryService.volume(values);days.add(new Point(day,volume.orders(),volume.units(),volume.sales(),OrderSummaryService.profit(values,views)));}
  return new Result(tenant,store,provider,range,timezone,start,end,List.copyOf(days),OrderSummaryService.volume(rows),OrderSummaryService.profit(rows,views),"Store-wide completed calendar days in "+timezone+"; Today is shown separately. Cancelled/test orders excluded. Existing current-cost estimates; incomplete amounts stay pending. Refunds remain a separate 30-day view. No currency conversion.");
 }
}
