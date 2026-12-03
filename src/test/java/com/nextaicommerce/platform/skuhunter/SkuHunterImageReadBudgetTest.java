package com.nextaicommerce.platform.skuhunter;
import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;
import java.util.*;import java.util.concurrent.atomic.AtomicLong;import org.junit.jupiter.api.Test;import org.springframework.jdbc.core.JdbcTemplate;import tools.jackson.databind.ObjectMapper;import com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeInput;
class SkuHunterImageReadBudgetTest {
 @Test void sharedWorkbookTransfersAndParsesOnceWhileKeepingExactChildReferences(){
  var json=spy(new ObjectMapper());var jdbc=mock(JdbcTemplate.class);UUID tenant=UUID.randomUUID(),store=UUID.randomUUID(),file=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
  var fixture=new SkuHunterImagesTest();String snapshot=json.writeValueAsString(new NativeInput[]{fixture.row("A","123","00123","4",false,"https://brand.example/a.jpg"),fixture.row("B","124","00124","8",false,"https://brand.example/b.jpg")});
  var links=List.of(Map.of("id",a.toString(),"seller_sku","A","base_product_key","123","upc","00123","pack_units",4),Map.of("id",b.toString(),"seller_sku","B","base_product_key","124","upc","00124","pack_units",8));var bytes=new AtomicLong();
  when(jdbc.queryForList(anyString(),eq(tenant),eq(store))).thenAnswer(call->{String sql=call.getArgument(0);var rows=new ArrayList<Map<String,Object>>();for(int i=0;i<(sql.contains("jsonb_agg")?1:2);i++){var link=links.get(i);var row=new HashMap<String,Object>(link);row.put("id",i==0?a:b);row.put("proposed_sku",link.get("seller_sku"));row.put("file_id",file);row.put("input_snapshot",snapshot);row.put("candidates",json.writeValueAsString(links));rows.add(row);bytes.addAndGet(snapshot.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);}return rows;});
  var result=SkuHunterImages.load(jdbc,json,tenant,store);assertEquals(2,result.size());assertEquals("https://brand.example/a.jpg",result.get(a).url());assertEquals("https://brand.example/b.jpg",result.get(b).url());assertEquals(snapshot.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,bytes.get(),"A shared file snapshot must cross JDBC only once");verify(json,times(1)).readValue(snapshot,NativeInput[].class);
 }
}
