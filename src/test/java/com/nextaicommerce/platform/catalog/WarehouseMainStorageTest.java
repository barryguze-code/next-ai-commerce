package com.nextaicommerce.platform.catalog;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.sql.Connection;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

class WarehouseMainStorageTest {
 static class Db extends JdbcTemplate {
  UUID warehouse=UUID.randomUUID();long duplicates;int collisions;boolean failLocation,failDetails;List<String> codes=new ArrayList<>(),writes=new ArrayList<>();List<Object[]> values=new ArrayList<>();
  @Override public void execute(String sql){}
  @Override @SuppressWarnings("unchecked") public <T>T queryForObject(String sql,Class<T> type,Object...args){
   if(sql.startsWith("SELECT set_config"))return (T)args[0];
   if(sql.contains("pg_advisory"))return null;
   if(sql.startsWith("SELECT count"))return (T)Long.valueOf(duplicates);
   if(sql.startsWith("INSERT INTO warehouses")){writes.add(sql);values.add(args);return (T)warehouse;}
   throw new AssertionError(sql);
  }
  @Override public int update(String sql,Object...args){writes.add(sql);values.add(args);
   if(sql.contains("INSERT INTO warehouse_locations")){assertTrue(sql.contains("ON CONFLICT (tenant_id,upper(code)) DO NOTHING"));assertEquals("Main storage",sql.contains("'Main storage'")?"Main storage":"");codes.add((String)args[2]);if(failLocation)throw new IllegalStateException("location failed");return codes.size()<=collisions?0:1;}
   if(failDetails&&sql.startsWith("UPDATE warehouses"))throw new IllegalStateException("details failed");return 1;
  }
  @Override @SuppressWarnings("unchecked") public <T>List<T> query(String sql,RowMapper<T> mapper,Object...args){assertTrue(sql.contains("tenant_id=? AND id=? FOR UPDATE"));return (List<T>)List.of(warehouse);}
 }
 static class Repo extends CatalogRepository {Repo(Db db){super(db);}@Override public WarehouseDetails warehouseDetails(UUID tenant,UUID id){return new WarehouseDetails(id,"North",false,"","","","","","",List.of(),"ACTIVE");}}
 static class Fixture {
  UUID tenant=UUID.randomUUID();Db db=new Db();Connection connection=mock(Connection.class);CatalogRepository repo;
  Fixture()throws Exception{var ds=mock(DataSource.class);when(ds.getConnection()).thenReturn(connection);when(connection.getAutoCommit()).thenReturn(true);var proxy=new ProxyFactory(new Repo(db));proxy.setProxyTargetClass(true);proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(ds),new AnnotationTransactionAttributeSource()));repo=(CatalogRepository)proxy.getProxy();}
  void save(UUID id){repo.saveWarehouse(tenant,id,"North Warehouse","1 Main St","","Dallas","TX","75201","US",List.of(),List.of());}
 }
 @Test void newWarehouseCreatesOneActiveMainStorageInSameTenantAndTransaction()throws Exception{var f=new Fixture();assertEquals(f.db.warehouse,f.repo.addWarehouse(f.tenant," North Warehouse "));assertEquals(List.of("MAIN"),f.db.codes);assertEquals(f.tenant,f.db.values.get(1)[0]);assertEquals(f.db.warehouse,f.db.values.get(1)[1]);assertTrue(f.db.writes.get(1).contains("'ACTIVE'"));verify(f.connection).commit();verify(f.connection,never()).rollback();}
 @Test void accountCodeCollisionsAllocateReadableCodeWithoutTouchingOldMain()throws Exception{var f=new Fixture();f.db.collisions=2;f.repo.addWarehouse(f.tenant,"North Warehouse");assertEquals(List.of("MAIN","NORTH-WAREHOUSE-MAIN","NORTH-WAREHOUSE-MAIN-2"),f.db.codes);assertTrue(f.db.writes.stream().allMatch(s->s.stripLeading().startsWith("INSERT")));}
 @Test void duplicateWarehouseRetryCannotCreateAnotherLocation()throws Exception{var f=new Fixture();f.db.duplicates=1;assertThrows(IllegalArgumentException.class,()->f.repo.addWarehouse(f.tenant,"North Warehouse"));assertTrue(f.db.writes.isEmpty());verify(f.connection).rollback();}
 @Test void locationFailureRollsBackWholeWarehouseCreation()throws Exception{var f=new Fixture();f.db.failLocation=true;assertThrows(IllegalStateException.class,()->f.repo.addWarehouse(f.tenant,"North"));verify(f.connection).rollback();verify(f.connection,never()).commit();}
 @Test void fullEditorCreationCommitsWarehouseAndStorageTogether()throws Exception{var f=new Fixture();f.save(null);assertEquals(List.of("MAIN"),f.db.codes);assertEquals(f.tenant,f.db.values.get(1)[0]);assertEquals(f.db.warehouse,f.db.values.get(1)[1]);verify(f.connection).commit();verify(f.connection,never()).rollback();}
 @Test void fullEditorCreationUsesSameMainStorageAndLaterFailureRollsBackBoth()throws Exception{var f=new Fixture();f.db.failDetails=true;assertThrows(IllegalStateException.class,()->f.save(null));assertEquals(List.of("MAIN"),f.db.codes);verify(f.connection).rollback();verify(f.connection,never()).commit();}
 @Test void editingExistingWarehouseDoesNotBackfillOrRenameLocations()throws Exception{var f=new Fixture();f.save(f.db.warehouse);assertTrue(f.db.codes.isEmpty());assertTrue(f.db.writes.stream().noneMatch(s->s.contains("warehouse_locations")||s.contains("INSERT INTO warehouses")));verify(f.connection).commit();}
 @Test void boundedExhaustionRollsBackAndLongOrNonAsciiNamesRemainValidCodes()throws Exception{for(String name:List.of("東京","N".repeat(160))){var f=new Fixture();f.db.collisions=101;assertThrows(IllegalArgumentException.class,()->f.repo.addWarehouse(f.tenant,name));assertEquals(101,f.db.codes.size());assertTrue(f.db.codes.stream().allMatch(c->c.length()<=80&&c.matches("[A-Z0-9][A-Z0-9._/-]{0,79}")));verify(f.connection).rollback();}}
}
