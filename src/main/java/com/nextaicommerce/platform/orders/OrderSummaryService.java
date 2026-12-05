package com.nextaicommerce.platform.orders;

import com.nextaicommerce.platform.shopify.ShopifyOrderReadRepository;
import com.nextaicommerce.platform.profit.*;
import java.util.*;import java.math.BigDecimal;import java.time.*;
import org.springframework.stereotype.Service;

/** Explicit disclosure read. No collectors, inventory mutations or provider-crossing estimates. */
@Service
public class OrderSummaryService {
 public record Money(String currency,BigDecimal amount,long pending){}
 public record Volume(long orders,long units,List<Money> sales){}
 public record Profit(String currency,BigDecimal amount,long estimated,long pending){}
 public record Result(UUID account,UUID store,String provider,Volume today,Volume matching,Volume thirtyDays,List<Profit> todayProfit,List<Profit> matchingProfit,List<Profit> thirtyDaysProfit,List<SkuRefundHistory.RefundTotal> refunds,boolean refundsAvailable,String basis,String profitBasis){}
 private final OrderRepository amazon;private final OrderProfitSummary amazonProfit;private final ShopifyOrderReadRepository shopify;private final ShopifyOrderProfitRepository shopifyProfit;
 public OrderSummaryService(OrderRepository a,OrderProfitSummary p,ShopifyOrderReadRepository s,ShopifyOrderProfitRepository sp){amazon=a;amazonProfit=p;shopify=s;shopifyProfit=sp;}
 public Result read(UUID tenant,UUID store,String provider,String zone,String status,String q,Map<String,String> filters){return read(tenant,store,provider,zone,status,q,filters,false);}
 public Result read(UUID tenant,UUID store,String provider,String zone,String status,String q,Map<String,String> filters,boolean compact){
  boolean includeMatching=!compact;
  if("AMAZON".equals(provider)){
   var totals=amazon.summary(tenant,store);var matching=includeMatching?amazon.filteredSummary(tenant,store,status,q,filters):new OrderRepository.FilteredSummary(0,0,List.of());var profit=amazonProfit.get(tenant,store,status,q,filters,compact,includeMatching);
   return new Result(tenant,store,provider,new Volume(totals.todayOrders(),totals.todayUnits(),List.of(new Money("USD",totals.todaySales(),0))),
    new Volume(matching.orders(),matching.units(),matching.amounts().stream().map(m->new Money(m.currency(),m.sales(),0)).toList()),
    new Volume(profit.volumeThirtyDays().orders(),profit.volumeThirtyDays().units(),List.of(new Money("USD",totals.sales30Days(),0))),
    dollars(profit.today()),dollars(profit.filtered()),dollars(profit.thirtyDays()),profit.refundsThirtyDays(),true,
    "Today uses the store's day. Sales retain the existing Amazon item-price/customer-shipping rules and exclude cancelled orders. 30-day volume includes cancelled orders; matching counts cover all matching orders, not this page.",
    "Existing current-cost estimates before refunds. Pending costs remain pending. Cached by the existing profit service for up to one minute.");
  }
  if(!"SHOPIFY".equals(provider))throw new IllegalArgumentException("Unsupported order provider");
  Instant now=Instant.now(),cutoff=now.minus(Duration.ofDays(30)),today=LocalDate.ofInstant(now,ZoneId.of(zone)).atStartOfDay(ZoneId.of(zone)).toInstant();
  var recent=shopify.summaryOrders(tenant,store,"ALL","",compact?today:(cutoff.isBefore(today)?cutoff:today));var matching=includeMatching?shopify.summaryOrders(tenant,store,status,q,null):List.<ShopifyOrderReadRepository.SummaryOrder>of();
  var nextDay=LocalDate.ofInstant(now,ZoneId.of(zone)).plusDays(1).atStartOfDay(ZoneId.of(zone)).toInstant();
  var day=recent.stream().filter(r->!r.created().isBefore(today)&&r.created().isBefore(nextDay)&&!r.test()&&!r.cancelled()).toList();
  var month=compact?List.<ShopifyOrderReadRepository.SummaryOrder>of():recent.stream().filter(r->!r.created().isBefore(cutoff)&&!r.created().isAfter(now)&&!r.test()).toList();
  var union=new LinkedHashMap<String,ShopifyOrderReadRepository.SummaryOrder>();for(var rows:List.of(day,month,matching))for(var r:rows)if(!r.test()&&!r.cancelled())union.put(r.id(),r);
  var keys=new ArrayList<>(union.keySet());var views=new HashMap<String,ProfitRepository.View>();
  for(int i=0;i<keys.size();i+=100)views.putAll(shopifyProfit.orders(tenant,store,keys.subList(i,Math.min(i+100,keys.size()))));
  return new Result(tenant,store,provider,volume(day),volume(matching),volume(month),profit(day,views),profit(matching,views),profit(month,views),List.of(),false,
   "Today uses the store's day; 30 days is a rolling window. Sales are imported Shopify item-line totals, grouped by currency, excluding test/cancelled orders. Missing or incomplete sales stay pending. Matching counts retain the table's full scope; 30-day volume excludes test orders and includes cancelled orders.",
   "Existing Shopify current-cost estimates: excludes payment fees, taxes, refunds and customer shipping. Missing mapping, costs, shipping or complete evidence remain pending. No currency conversion. Shopify refund totals are unavailable here.");
 }
 private static List<Profit> dollars(OrderProfitSummary.Total t){return List.of(new Profit("USD",t.amount(),t.estimated(),t.pending()));}
 static Volume volume(List<ShopifyOrderReadRepository.SummaryOrder> rows){var sums=new TreeMap<String,BigDecimal>();var pending=new TreeMap<String,Long>();var known=new HashMap<String,Long>();
  for(var r:rows)if(!r.test()&&!r.cancelled()){sums.putIfAbsent(r.currency(),BigDecimal.ZERO);if(!r.complete()||r.sales()==null||r.pendingSales()>0)pending.merge(r.currency(),1L,Long::sum);else{sums.merge(r.currency(),r.sales(),BigDecimal::add);known.merge(r.currency(),1L,Long::sum);}}
  return new Volume(rows.size(),rows.stream().mapToLong(ShopifyOrderReadRepository.SummaryOrder::units).sum(),sums.entrySet().stream().map(e->new Money(e.getKey(),known.getOrDefault(e.getKey(),0L)==0&&pending.getOrDefault(e.getKey(),0L)>0?null:e.getValue(),pending.getOrDefault(e.getKey(),0L))).toList());
 }
 static List<Profit> profit(List<ShopifyOrderReadRepository.SummaryOrder> rows,Map<String,ProfitRepository.View> views){var amounts=new TreeMap<String,BigDecimal>();var known=new HashMap<String,Long>();var pending=new HashMap<String,Long>();
  for(var r:rows)if(!r.test()&&!r.cancelled()){String c=r.currency();amounts.putIfAbsent(c,BigDecimal.ZERO);var v=views.get(r.id());if(v==null||!c.equals(v.currency())||v.totals()==null||v.totals().profit()==null)pending.merge(c,1L,Long::sum);else{amounts.merge(c,v.totals().profit(),BigDecimal::add);known.merge(c,1L,Long::sum);}}
  return amounts.entrySet().stream().map(e->new Profit(e.getKey(),e.getValue(),known.getOrDefault(e.getKey(),0L),pending.getOrDefault(e.getKey(),0L))).toList();
 }
}
