package com.nextaicommerce.platform.skuhunter;
import java.time.*;import java.sql.Timestamp;import java.util.*;import org.springframework.jdbc.core.JdbcTemplate;
/** Local synchronized evidence only. Created means observed identity, never active or upload acceptance. */
public final class SkuHunterCreation {
 public record Evidence(Instant observedAt,String listingStatus,String platformStatus,Instant eventAt,String dateBasis,String sellerSku){public Evidence(Instant seen,String listing,String platform,Instant event,String basis){this(seen,listing,platform,event,basis,null);}}
 static Map<String,Evidence> read(JdbcTemplate jdbc,UUID tenant,UUID store,String market,Set<String> skus){
  if(skus.isEmpty())return Map.of();if(skus.size()>2000)throw new IllegalArgumentException("Narrow the SKU status set.");
  var lookup=new LinkedHashSet<String>();for(String sku:skus)lookup.addAll(SkuHunterSkuIdentity.variants(sku));
  var rows=jdbc.queryForList("SELECT seller_sku,listing_status,platform_status,last_seen_at,open_date,first_seen_at FROM amazon_listings WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND seller_sku=ANY(?::text[]) ORDER BY seller_sku LIMIT 4001",tenant,store,market,lookup.toArray(String[]::new));
  if(rows.size()>4000)throw new IllegalArgumentException("Narrow the SKU status evidence.");var observed=new HashMap<String,Evidence>();
  for(var row:rows){String sku=Objects.toString(row.get("seller_sku"),"");Object seen=row.get("last_seen_at");Instant at=seen instanceof Timestamp t?t.toInstant():seen instanceof Instant t?t:null;
   if(!lookup.contains(sku)||at==null||!at.isAfter(Instant.EPOCH)||at.isAfter(Instant.now()))continue;
   if(observed.put(sku,evidence(at,row))!=null)throw new IllegalArgumentException("Ambiguous SKU creation evidence.");
  }var result=new HashMap<String,Evidence>();for(String requested:skus){String actual=SkuHunterSkuIdentity.resolve(requested,observed.keySet());if(actual!=null)result.put(requested,observed.get(actual));}return Map.copyOf(result);
 }
 private static Instant time(Object value){return value instanceof Timestamp t?t.toInstant():value instanceof Instant t?t:null;}
 private static boolean valid(Instant at){return at!=null&&at.isAfter(Instant.EPOCH)&&!at.isAfter(Instant.now());}
 private static Evidence evidence(Instant seen,Map<String,Object> row){Instant open=time(row.get("open_date")),first=time(row.get("first_seen_at"));return new Evidence(seen,Objects.toString(row.get("listing_status"),"Unknown"),Objects.toString(row.get("platform_status"),"Unknown"),valid(open)?open:valid(first)?first:null,valid(open)?"Created":"Confirmed",row.get("seller_sku").toString());}
}
