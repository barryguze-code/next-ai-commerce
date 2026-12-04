package com.nextaicommerce.platform.receiving;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.sql.Connection;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.nextaicommerce.platform.config.*;

class InventoryCaseSizeSaveTest {
 @Test void accountOnlySaveInvalidatesShelfAfterCommitButFailedSaveDoesNot() throws Exception {
  var connection=mock(Connection.class);when(connection.getAutoCommit()).thenReturn(true);
  var source=mock(DataSource.class);when(source.getConnection()).thenReturn(connection);
  var cache=new PlatformReadCache(true,Duration.ofSeconds(30),16);
  try(var beans=new AnnotationConfigApplicationContext()){
   beans.register(ReadCacheConfiguration.class);beans.registerBean(PlatformReadCache.class,()->cache);
   beans.registerBean(DataSourceTransactionManager.class,()->new DataSourceTransactionManager(source));beans.refresh();
   var jdbc=mock(JdbcTemplate.class);UUID tenant=UUID.randomUUID(),item=UUID.randomUUID();
   String update="UPDATE account_catalog_items SET replenishment_units_per_case=? WHERE tenant_id=? AND id=?";
   when(jdbc.update(update,6,tenant,item)).thenReturn(1);
   var service=new ReplenishmentSuggestions(jdbc,new TransactionTemplate(beans.getBean(DataSourceTransactionManager.class)),null,null);
   try{
    var loads=new AtomicInteger();assertThat(cache.get(tenant,"warehouse-display","shelf",loads::incrementAndGet)).isEqualTo(1);
    service.saveCaseSize(tenant,item,6);
    verify(jdbc).update(update,6,tenant,item);
    verify(jdbc).queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
    assertThat(cache.get(tenant,"warehouse-display","shelf",loads::incrementAndGet)).isEqualTo(2);
    assertThatThrownBy(()->service.saveCaseSize(tenant,UUID.randomUUID(),6)).isInstanceOf(IllegalArgumentException.class);
    assertThat(cache.get(tenant,"warehouse-display","shelf",loads::incrementAndGet)).isEqualTo(2);
    assertThatThrownBy(()->service.saveCaseSize(tenant,item,0)).isInstanceOf(IllegalArgumentException.class);
    verify(jdbc,never()).update(contains("global_catalog_products"),any(Object[].class));
   }finally{service.stopWorker();}
  }
 }
}
