package com.nextaicommerce.platform.sync;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;import java.util.*;import java.sql.ResultSet;import org.springframework.jdbc.core.*;import com.nextaicommerce.platform.config.LocalIntegrationSafety;
class AmazonManualListingPendingTest{
 @Test void currentManualRunBlocksDuplicateWhileUnallowedImportedJobsDoNot()throws Exception{
  UUID tenant=UUID.randomUUID(),store=UUID.randomUUID(),run=UUID.randomUUID();var jdbc=mock(JdbcTemplate.class);var safety=new LocalIntegrationSafety(true);try(var permit=safety.manualRequest()){safety.allowRun(run);}var sync=new AmazonManualListingSync(jdbc);sync.configureLocalSafety(safety);
  doAnswer(invocation->{String sql=invocation.getArgument(0);var rs=mock(ResultSet.class);when(rs.next()).thenReturn(true);if(sql.contains("bool_or")){assertTrue(sql.contains("tenant_id=? AND marketplace_connection_id=?"));assertTrue(sql.contains("sync_run_id IN (?)"));Object[] args=(Object[])invocation.getRawArguments()[2];assertArrayEquals(new Object[]{tenant,store,run},args);when(rs.getBoolean(1)).thenReturn(true);}else{when(rs.getString(1)).thenReturn("ACTIVE");}return ((ResultSetExtractor<?>)invocation.getArgument(1)).extractData(rs);}).when(jdbc).query(anyString(),any(ResultSetExtractor.class),any(Object[].class));
  var state=sync.availability(tenant,store);assertEquals("QUEUED",state.stage());assertFalse(state.allowed());assertFalse(state.running());
 }
 @Test void importedPendingWithoutManualPermitDoesNotAuthorizeOrResumeCollection()throws Exception{
  var jdbc=mock(JdbcTemplate.class);var sync=new AmazonManualListingSync(jdbc);sync.configureLocalSafety(new LocalIntegrationSafety(true));
  doAnswer(invocation->{String sql=invocation.getArgument(0);assertFalse(sql.contains("bool_or"));var rs=mock(ResultSet.class);when(rs.next()).thenReturn(true);when(rs.getString(1)).thenReturn("ACTIVE");when(rs.getBoolean(2)).thenReturn(true);return ((ResultSetExtractor<?>)invocation.getArgument(1)).extractData(rs);}).when(jdbc).query(anyString(),any(ResultSetExtractor.class),any(Object[].class));
  var state=sync.availability(UUID.randomUUID(),UUID.randomUUID());assertEquals("IDLE",state.stage());assertTrue(state.allowed());
  verify(jdbc,never()).update(anyString(),any(Object[].class));
 }
}
